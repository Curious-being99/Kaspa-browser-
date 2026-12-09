//! Experimental Kaspa Relay Protocol (KRP/1) Entry & Exit Relay server components.
//!
//! Entry relays peel the outer X25519/ChaCha20-Poly1305 envelope and forward the inner
//! cell to public exit relays without decrypting the exit request. Exit relays peel
//! the inner cell and perform outbound public HTTP(S) fetches only.

use serde::{Deserialize, Serialize};
use std::sync::Arc;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use zeroize::Zeroizing;

use crate::crypto::{
    bytes_to_hex, chacha20_poly1305_decrypt, chacha20_poly1305_encrypt, generate_nonce_96,
    hex_to_bytes_strict, hkdf_sha256, x25519_diffie_hellman,
};
use crate::privacy::PrivacyGuard;
use crate::relay::{decode_strict_32_byte_key, KrpFrame, KRP_CELL_SIZE, KRP_MAGIC};

const MAX_EXIT_RESPONSE_BYTES: usize = 4 * 1024 * 1024;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RelayServerRole {
    EntryNode,
    ExitNode,
}

#[derive(Debug, Clone)]
pub struct KrpRelayServerConfig {
    pub role: RelayServerRole,
    pub listen_address: String,
    pub listen_port: u16,
    pub private_key_hex: String,
    pub public_key_hex: String,
    pub allow_local_relays: bool,
}

pub struct KrpRelayServer {
    config: KrpRelayServerConfig,
    http_client: reqwest::Client,
}

impl KrpRelayServer {
    pub fn new(config: KrpRelayServerConfig) -> Self {
        let http_client = reqwest::Client::builder()
            .user_agent("Mozilla/5.0 (Linux; Android 14; Mobile; KRP1/1.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.6613.127 Mobile Safari/537.36")
            .timeout(std::time::Duration::from_secs(15))
            .redirect(reqwest::redirect::Policy::limited(5))
            .gzip(true)
            .brotli(true)
            .build()
            .unwrap_or_default();

        Self {
            config,
            http_client,
        }
    }

    pub async fn start(&self) -> Result<(), Box<dyn std::error::Error + Send + Sync>> {
        let _ = decode_strict_32_byte_key(&self.config.private_key_hex)?;
        let addr = format!("{}:{}", self.config.listen_address, self.config.listen_port);
        let listener = TcpListener::bind(&addr).await?;
        println!(
            "[KRP/1 Relay Server] Listening on {} as {:?}...",
            addr, self.config.role
        );

        let server_arc = Arc::new(self.clone_self());

        loop {
            match listener.accept().await {
                Ok((socket, peer_addr)) => {
                    let server_ref = Arc::clone(&server_arc);
                    tokio::spawn(async move {
                        if let Err(e) = server_ref.handle_connection(socket).await {
                            eprintln!("[KRP/1 Relay Server] Client error {}: {}", peer_addr, e);
                        }
                    });
                }
                Err(e) => {
                    eprintln!("[KRP/1 Relay Server] Accept error: {}", e);
                }
            }
        }
    }

    fn clone_self(&self) -> Self {
        Self {
            config: self.config.clone(),
            http_client: self.http_client.clone(),
        }
    }

    fn load_private_key(&self) -> Result<Zeroizing<[u8; 32]>, &'static str> {
        decode_strict_32_byte_key(&self.config.private_key_hex).map(Zeroizing::new)
    }

    async fn handle_connection(
        &self,
        mut socket: TcpStream,
    ) -> Result<(), Box<dyn std::error::Error + Send + Sync>> {
        let mut buffer = [0u8; KRP_CELL_SIZE * 4];
        let n = socket.read(&mut buffer).await?;
        if n < KRP_CELL_SIZE {
            return Err("Received packet smaller than 1024-byte KRP cell".into());
        }

        let frame = KrpFrame::deserialize_from_cell(&buffer[..n])?;

        match self.config.role {
            RelayServerRole::EntryNode => {
                self.process_entry_relay(&mut socket, &frame).await?;
            }
            RelayServerRole::ExitNode => {
                self.process_exit_relay(&mut socket, &frame).await?;
            }
        }

        Ok(())
    }

    async fn process_entry_relay(
        &self,
        socket: &mut TcpStream,
        frame: &KrpFrame,
    ) -> Result<(), Box<dyn std::error::Error + Send + Sync>> {
        let node_priv = self.load_private_key()?;
        let shared_secret = Zeroizing::new(x25519_diffie_hellman(&node_priv, &frame.ephemeral_pubkey));
        let entry_key_vec = Zeroizing::new(hkdf_sha256(
            &frame.hkdf_salt,
            shared_secret.as_ref(),
            b"KRP1-Entry-Session-Key",
            32,
        ));
        let mut entry_key = Zeroizing::new([0u8; 32]);
        entry_key.copy_from_slice(&entry_key_vec[..32]);

        let outer_plaintext = chacha20_poly1305_decrypt(
            &entry_key,
            &frame.nonce,
            &frame.ciphertext,
            &frame.tag,
            b"KRP1-Outer-AAD-Entry",
        )?;

        let outer_str = String::from_utf8(outer_plaintext)?;

        #[derive(Deserialize)]
        struct OuterEnvelope {
            exit_host: String,
            exit_port: u16,
            inner_nonce_hex: String,
            inner_ciphertext_hex: String,
            inner_tag_hex: String,
            client_pubkey_hex: String,
        }

        let outer: OuterEnvelope = serde_json::from_str(&outer_str)?;
        if outer.exit_port == 0 {
            return Err("Invalid exit relay port".into());
        }
        if !self.config.allow_local_relays
            && PrivacyGuard::is_loopback_or_private_host(&outer.exit_host)
        {
            return Err("Refusing to forward KRP1 circuit to private or loopback exit host".into());
        }

        let inner_nonce_bytes = hex_to_bytes_strict(&outer.inner_nonce_hex)?;
        let inner_ciphertext_bytes = hex_to_bytes_strict(&outer.inner_ciphertext_hex)?;
        let inner_tag_bytes = hex_to_bytes_strict(&outer.inner_tag_hex)?;
        let client_pub_bytes = hex_to_bytes_strict(&outer.client_pubkey_hex)?;

        let inner_nonce: [u8; 12] = inner_nonce_bytes
            .as_slice()
            .try_into()
            .map_err(|_| "invalid inner nonce length")?;

        let inner_tag: [u8; 16] = inner_tag_bytes
            .as_slice()
            .try_into()
            .map_err(|_| "invalid inner authentication tag length")?;

        let client_pub: [u8; 32] = client_pub_bytes
            .as_slice()
            .try_into()
            .map_err(|_| "invalid client public key length")?;

        let inner_payload_len = u16::try_from(inner_ciphertext_bytes.len())
            .map_err(|_| "inner ciphertext exceeds maximum KRP1 frame payload")?;

        let inner_frame = KrpFrame {
            magic: *KRP_MAGIC,
            version: 1,
            frame_type: 2,
            circuit_id: frame.circuit_id,
            ephemeral_pubkey: client_pub,
            nonce: inner_nonce,
            hkdf_salt: frame.hkdf_salt,
            payload_len: inner_payload_len,
            ciphertext: inner_ciphertext_bytes,
            tag: inner_tag,
        };

        let forwarded_cell = inner_frame.serialize_to_1024_cell();

        let exit_addr = format!("{}:{}", outer.exit_host, outer.exit_port);
        let mut exit_stream = TcpStream::connect(&exit_addr)
            .await
            .map_err(|e| format!("Exit node TCP connection error {}: {}", exit_addr, e))?;

        exit_stream.write_all(&forwarded_cell).await?;

        let mut exit_resp_buf = [0u8; KRP_CELL_SIZE * 4];
        let resp_len = exit_stream.read(&mut exit_resp_buf).await?;

        if resp_len > 0 {
            socket.write_all(&exit_resp_buf[..resp_len]).await?;
        } else {
            return Err("Exit node closed stream with zero-byte response".into());
        }

        Ok(())
    }

    async fn process_exit_relay(
        &self,
        socket: &mut TcpStream,
        frame: &KrpFrame,
    ) -> Result<(), Box<dyn std::error::Error + Send + Sync>> {
        let node_priv = self.load_private_key()?;
        let shared_secret = Zeroizing::new(x25519_diffie_hellman(&node_priv, &frame.ephemeral_pubkey));
        let exit_key_vec = Zeroizing::new(hkdf_sha256(
            &frame.hkdf_salt,
            shared_secret.as_ref(),
            b"KRP1-Exit-Session-Key",
            32,
        ));
        let mut exit_key = Zeroizing::new([0u8; 32]);
        exit_key.copy_from_slice(&exit_key_vec[..32]);

        let inner_plaintext = chacha20_poly1305_decrypt(
            &exit_key,
            &frame.nonce,
            &frame.ciphertext,
            &frame.tag,
            b"KRP1-Inner-AAD-Exit",
        )?;

        let inner_str = String::from_utf8(inner_plaintext)?;

        #[derive(Deserialize)]
        struct InnerPayload {
            destination_url: String,
            method: String,
            headers: String,
            body_hex: Option<String>,
        }

        let inner: InnerPayload = serde_json::from_str(&inner_str)?;
        if !PrivacyGuard::is_public_http_url(&inner.destination_url) {
            return Err("Exit relay refused non-public or non-HTTP(S) destination URL".into());
        }

        let mut req = self.http_client.request(
            reqwest::Method::from_bytes(inner.method.as_bytes())?,
            &inner.destination_url,
        );

        let mut has_ua = false;
        if let Ok(headers_map) =
            serde_json::from_str::<std::collections::HashMap<String, String>>(&inner.headers)
        {
            for (k, v) in headers_map {
                if k.eq_ignore_ascii_case("user-agent") {
                    has_ua = true;
                }
                req = req.header(&k, &v);
            }
        }

        if !has_ua {
            req = req
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile; KRP1/1.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.6613.127 Mobile Safari/537.36")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9");
        }

        if let Some(body_hex) = inner.body_hex {
            let body_bytes = hex_to_bytes_strict(&body_hex)?;
            if !body_bytes.is_empty() {
                req = req.body(body_bytes);
            }
        }

        let mut resp = req.send().await?;
        let status = resp.status().as_u16();

        let mut hdrs = std::collections::HashMap::new();
        for (k, v) in resp.headers().iter() {
            let key_lower = k.as_str().to_ascii_lowercase();
            if key_lower == "content-encoding"
                || key_lower == "transfer-encoding"
                || key_lower == "content-length"
            {
                continue;
            }
            if let Ok(val_str) = v.to_str() {
                hdrs.insert(k.as_str().to_string(), val_str.to_string());
            }
        }

        if let Some(len) = resp.content_length() {
            if len as usize > MAX_EXIT_RESPONSE_BYTES {
                return Err("Exit relay target response exceeds size cap".into());
            }
        }
        let mut body_bytes = Vec::new();
        while let Some(chunk) = resp.chunk().await? {
            if body_bytes.len().saturating_add(chunk.len()) > MAX_EXIT_RESPONSE_BYTES {
                return Err("Exit relay target response exceeded 4 MiB streaming limit".into());
            }
            body_bytes.extend_from_slice(&chunk);
        }

        #[derive(Serialize)]
        struct ExitResponsePayload {
            status_code: u16,
            status_message: String,
            headers: std::collections::HashMap<String, String>,
            body_hex: String,
            exit_node_ip: String,
        }

        let exit_resp = ExitResponsePayload {
            status_code: status,
            status_message: "OK".to_string(),
            headers: hdrs,
            body_hex: bytes_to_hex(&body_bytes),
            exit_node_ip: self.config.listen_address.clone(),
        };

        let resp_json = serde_json::to_string(&exit_resp)?;
        let resp_nonce = generate_nonce_96();

        let (resp_ciphertext, resp_tag) = chacha20_poly1305_encrypt(
            &exit_key,
            &resp_nonce,
            resp_json.as_bytes(),
            b"KRP1-Response-AAD-Exit",
        );

        let resp_payload_len = u16::try_from(resp_ciphertext.len())
            .map_err(|_| "Exit response ciphertext exceeds KRP1 65535-byte frame limit")?;

        let resp_frame = KrpFrame {
            magic: *KRP_MAGIC,
            version: 1,
            frame_type: 2,
            circuit_id: frame.circuit_id,
            ephemeral_pubkey: frame.ephemeral_pubkey,
            nonce: resp_nonce,
            hkdf_salt: frame.hkdf_salt,
            payload_len: resp_payload_len,
            ciphertext: resp_ciphertext,
            tag: resp_tag,
        };

        let resp_cell = resp_frame.serialize_to_1024_cell();
        socket.write_all(&resp_cell).await?;

        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::crypto::generate_x25519_keypair;

    #[test]
    fn test_relay_server_rejects_invalid_or_all_zero_private_key() {
        let server_zero = KrpRelayServer::new(KrpRelayServerConfig {
            role: RelayServerRole::EntryNode,
            listen_address: "127.0.0.1".to_string(),
            listen_port: 8443,
            private_key_hex: "00".repeat(32),
            public_key_hex: "11".repeat(32),
            allow_local_relays: false,
        });
        assert!(server_zero.load_private_key().is_err());

        let (priv_k, pub_k) = generate_x25519_keypair();
        let server_valid = KrpRelayServer::new(KrpRelayServerConfig {
            role: RelayServerRole::ExitNode,
            listen_address: "127.0.0.1".to_string(),
            listen_port: 8444,
            private_key_hex: bytes_to_hex(&priv_k),
            public_key_hex: bytes_to_hex(&pub_k),
            allow_local_relays: false,
        });
        assert!(server_valid.load_private_key().is_ok());
    }
}
