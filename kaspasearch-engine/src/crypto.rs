//! Transport, cache, and helper cryptographic primitives for Kaspa Browser
//! (SHA-256, OS CSPRNG, X25519, HKDF-SHA256, and ChaCha20-Poly1305 AEAD).
//! Wallet mnemonic derivation and transaction signing live in `kaspawallet-signer`.

use zeroize::Zeroize;

// ============================================================================
// 1. SHA-256 Digest Engine (FIPS 180-4)
// ============================================================================

pub struct Sha256 {
    state: [u32; 8],
    buffer: [u8; 64],
    buffer_len: usize,
    total_len: u64,
}

impl Default for Sha256 {
    fn default() -> Self {
        Self::new()
    }
}

const K: [u32; 64] = [
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
];

impl Sha256 {
    pub fn new() -> Self {
        Self {
            state: [
                0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a,
                0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19,
            ],
            buffer: [0u8; 64],
            buffer_len: 0,
            total_len: 0,
        }
    }

    pub fn update(&mut self, data: &[u8]) {
        self.total_len = self.total_len.wrapping_add(data.len() as u64);
        let mut offset = 0;
        while offset < data.len() {
            let space = 64 - self.buffer_len;
            let to_copy = std::cmp::min(space, data.len() - offset);
            self.buffer[self.buffer_len..self.buffer_len + to_copy]
                .copy_from_slice(&data[offset..offset + to_copy]);
            self.buffer_len += to_copy;
            offset += to_copy;

            if self.buffer_len == 64 {
                let mut block = self.buffer;
                self.process_block(&block);
                block.zeroize();
                self.buffer_len = 0;
            }
        }
    }

    pub fn finalize(mut self) -> [u8; 32] {
        let bit_len = self.total_len.wrapping_mul(8);
        self.buffer[self.buffer_len] = 0x80;
        self.buffer_len += 1;

        if self.buffer_len > 56 {
            self.buffer[self.buffer_len..64].fill(0);
            let mut block = self.buffer;
            self.process_block(&block);
            block.zeroize();
            self.buffer.zeroize();
            self.buffer_len = 0;
        }

        self.buffer[self.buffer_len..56].fill(0);

        let len_bytes = bit_len.to_be_bytes();
        self.buffer[56..64].copy_from_slice(&len_bytes);
        let mut block = self.buffer;
        self.process_block(&block);
        block.zeroize();
        self.buffer.zeroize();

        let mut output = [0u8; 32];
        for (i, word) in self.state.iter().enumerate() {
            output[i * 4..(i + 1) * 4].copy_from_slice(&word.to_be_bytes());
        }
        self.state.zeroize();
        output
    }

    fn process_block(&mut self, block: &[u8; 64]) {
        let mut w = [0u32; 64];
        for i in 0..16 {
            w[i] = u32::from_be_bytes([
                block[i * 4],
                block[i * 4 + 1],
                block[i * 4 + 2],
                block[i * 4 + 3],
            ]);
        }
        for i in 16..64 {
            let s0 = w[i - 15].rotate_right(7) ^ w[i - 15].rotate_right(18) ^ (w[i - 15] >> 3);
            let s1 = w[i - 2].rotate_right(17) ^ w[i - 2].rotate_right(19) ^ (w[i - 2] >> 10);
            w[i] = w[i - 16].wrapping_add(s0).wrapping_add(w[i - 7]).wrapping_add(s1);
        }

        let mut a = self.state[0];
        let mut b = self.state[1];
        let mut c = self.state[2];
        let mut d = self.state[3];
        let mut e = self.state[4];
        let mut f = self.state[5];
        let mut g = self.state[6];
        let mut h = self.state[7];

        for i in 0..64 {
            let s1 = e.rotate_right(6) ^ e.rotate_right(11) ^ e.rotate_right(25);
            let ch = (e & f) ^ ((!e) & g);
            let temp1 = h
                .wrapping_add(s1)
                .wrapping_add(ch)
                .wrapping_add(K[i])
                .wrapping_add(w[i]);
            let s0 = a.rotate_right(2) ^ a.rotate_right(13) ^ a.rotate_right(22);
            let maj = (a & b) ^ (a & c) ^ (b & c);
            let temp2 = s0.wrapping_add(maj);

            h = g;
            g = f;
            f = e;
            e = d.wrapping_add(temp1);
            d = c;
            c = b;
            b = a;
            a = temp1.wrapping_add(temp2);
        }

        self.state[0] = self.state[0].wrapping_add(a);
        self.state[1] = self.state[1].wrapping_add(b);
        self.state[2] = self.state[2].wrapping_add(c);
        self.state[3] = self.state[3].wrapping_add(d);
        self.state[4] = self.state[4].wrapping_add(e);
        self.state[5] = self.state[5].wrapping_add(f);
        self.state[6] = self.state[6].wrapping_add(g);
        self.state[7] = self.state[7].wrapping_add(h);
        w.zeroize();
    }
}

pub fn sha256(input: &str) -> String {
    let mut hasher = Sha256::new();
    hasher.update(input.as_bytes());
    let bytes = hasher.finalize();
    bytes_to_hex(&bytes)
}

pub fn sha256_raw(input: &[u8]) -> [u8; 32] {
    let mut hasher = Sha256::new();
    hasher.update(input);
    hasher.finalize()
}

pub fn sha256_bytes(input: &[u8]) -> String {
    let bytes = sha256_raw(input);
    bytes_to_hex(&bytes)
}

pub fn bytes_to_hex(bytes: &[u8]) -> String {
    let mut hex = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        use std::fmt::Write;
        let _ = write!(&mut hex, "{:02x}", b);
    }
    hex
}

pub fn hex_to_bytes(hex: &str) -> Vec<u8> {
    let stripped: String = hex
        .trim()
        .trim_start_matches("0x")
        .trim_start_matches("0X")
        .chars()
        .filter(|c| !c.is_whitespace())
        .collect();

    let mut clean_hex: String = stripped
        .chars()
        .take_while(|c| c.is_ascii_hexdigit())
        .collect();

    if clean_hex.is_empty() {
        return Vec::new();
    }

    if clean_hex.len() % 2 != 0 {
        clean_hex.insert(0, '0');
    }

    let mut bytes = Vec::with_capacity(clean_hex.len() / 2);
    let raw = clean_hex.as_bytes();
    for pair in raw.chunks_exact(2) {
        let d1 = (pair[0] as char).to_digit(16).unwrap_or(0);
        let d2 = (pair[1] as char).to_digit(16).unwrap_or(0);
        bytes.push(((d1 << 4) | d2) as u8);
    }
    bytes
}

pub fn hex_to_bytes_strict(hex: &str) -> Result<Vec<u8>, &'static str> {
    let clean = hex.trim().trim_start_matches("0x").trim_start_matches("0X");
    if clean.is_empty() || clean.len() % 2 != 0 {
        return Err("Invalid hex string length");
    }
    let mut bytes = Vec::with_capacity(clean.len() / 2);
    let raw = clean.as_bytes();
    for pair in raw.chunks_exact(2) {
        let Some(d1) = (pair[0] as char).to_digit(16) else {
            return Err("Invalid hex character");
        };
        let Some(d2) = (pair[1] as char).to_digit(16) else {
            return Err("Invalid hex character");
        };
        bytes.push(((d1 << 4) | d2) as u8);
    }
    Ok(bytes)
}

pub fn generate_cid(content: &str) -> String {
    let raw_hash = sha256(content);
    let mut short_base32 = String::with_capacity(32);
    for c in raw_hash.chars().take(32) {
        if c.is_ascii_digit() {
            let digit = c as u8 - b'0';
            short_base32.push((b'a' + digit) as char);
        } else {
            short_base32.push(c);
        }
    }
    format!("bafybei{}", short_base32)
}

// ============================================================================
// 2. Real CSPRNG Entropy Engine
// ============================================================================

/// Fills output buffer from the operating system CSPRNG.
/// Fails closed if the OS entropy source is unavailable.
pub fn fill_csprng_bytes(buf: &mut [u8]) {
    getrandom::getrandom(buf)
        .expect("operating-system CSPRNG unavailable; refusing insecure randomness");
}

/// Generates a fresh 96-bit AEAD nonce directly from the operating-system CSPRNG.
///
/// Keep the OS-random fill in this function so security analyzers can see that
/// the complete nonce buffer is overwritten with unpredictable bytes before use.
pub fn generate_nonce_96() -> [u8; 12] {
    let mut nonce = [0u8; 12];
    getrandom::getrandom(&mut nonce)
        .expect("operating-system CSPRNG unavailable; refusing insecure randomness");
    nonce
}

// ============================================================================
// 3. Curve25519 / X25519 Diffie-Hellman Key Exchange (RFC 7748 Verified)
// ============================================================================

pub fn generate_x25519_keypair() -> ([u8; 32], [u8; 32]) {
    use x25519_dalek::{PublicKey, StaticSecret};

    let mut priv_key = [0u8; 32];
    fill_csprng_bytes(&mut priv_key);
    let secret = StaticSecret::from(priv_key);
    let public = PublicKey::from(&secret);
    let clamped = secret.to_bytes();
    priv_key.zeroize();
    (clamped, public.to_bytes())
}

/// Computes X25519 shared secret S = scalar * point (RFC 7748).
pub fn x25519_diffie_hellman(priv_key: &[u8; 32], pub_key: &[u8; 32]) -> [u8; 32] {
    use x25519_dalek::{PublicKey, StaticSecret};

    let secret = StaticSecret::from(*priv_key);
    let public = PublicKey::from(*pub_key);
    secret.diffie_hellman(&public).to_bytes()
}

// ============================================================================
// 4. HKDF-SHA256 (RFC 5869) Key Derivation Function
// ============================================================================

pub fn hmac_sha256(key: &[u8], message: &[u8]) -> [u8; 32] {
    let mut prepared_key = [0u8; 64];
    if key.len() > 64 {
        let mut hashed = sha256_raw(key);
        prepared_key[..32].copy_from_slice(&hashed);
        hashed.zeroize();
    } else {
        prepared_key[..key.len()].copy_from_slice(key);
    }

    let mut o_pad = [0x5cu8; 64];
    let mut i_pad = [0x36u8; 64];
    for i in 0..64 {
        o_pad[i] ^= prepared_key[i];
        i_pad[i] ^= prepared_key[i];
    }
    prepared_key.zeroize();

    let mut inner_hasher = Sha256::new();
    inner_hasher.update(&i_pad);
    inner_hasher.update(message);
    let mut inner_hash = inner_hasher.finalize();
    i_pad.zeroize();

    let mut outer_hasher = Sha256::new();
    outer_hasher.update(&o_pad);
    outer_hasher.update(&inner_hash);
    o_pad.zeroize();
    inner_hash.zeroize();
    outer_hasher.finalize()
}

pub fn hkdf_sha256(salt: &[u8], ikm: &[u8], info: &[u8], length: usize) -> Vec<u8> {
    assert!(
        length <= 255 * 32,
        "HKDF-SHA256 output length exceeds RFC 5869 limit (8160 bytes)"
    );
    let mut prk = hmac_sha256(salt, ikm);
    let mut okm = Vec::with_capacity(length);
    let mut t = Vec::<u8>::new();
    let mut counter = 1u8;

    while okm.len() < length {
        let mut msg = Vec::with_capacity(t.len() + info.len() + 1);
        msg.extend_from_slice(&t);
        msg.extend_from_slice(info);
        msg.push(counter);

        t.zeroize();
        t = hmac_sha256(&prk, &msg).to_vec();
        msg.zeroize();
        let copy_len = std::cmp::min(t.len(), length - okm.len());
        okm.extend_from_slice(&t[..copy_len]);
        counter = counter
            .checked_add(1)
            .expect("HKDF counter overflow beyond 255 blocks");
    }
    prk.zeroize();
    t.zeroize();
    okm
}

// ============================================================================
// 5. ChaCha20 Stream Cipher & Poly1305 MAC Tags (RFC 8439) AEAD
// ============================================================================

fn chacha20_quarter_round(x: &mut [u32; 16], a: usize, b: usize, c: usize, d: usize) {
    x[a] = x[a].wrapping_add(x[b]); x[d] ^= x[a]; x[d] = x[d].rotate_left(16);
    x[c] = x[c].wrapping_add(x[d]); x[b] ^= x[c]; x[b] = x[b].rotate_left(12);
    x[a] = x[a].wrapping_add(x[b]); x[d] ^= x[a]; x[d] = x[d].rotate_left(8);
    x[c] = x[c].wrapping_add(x[d]); x[b] ^= x[c]; x[b] = x[b].rotate_left(7);
}

pub fn chacha20_block(key: &[u8; 32], counter: u32, nonce: &[u8; 12]) -> [u8; 64] {
    let mut state = [0u32; 16];
    state[0] = 0x61707865;
    state[1] = 0x3320646e;
    state[2] = 0x79622d32;
    state[3] = 0x6b206574;

    for i in 0..8 {
        state[4 + i] = u32::from_le_bytes([
            key[i * 4],
            key[i * 4 + 1],
            key[i * 4 + 2],
            key[i * 4 + 3],
        ]);
    }

    state[12] = counter;
    for i in 0..3 {
        state[13 + i] = u32::from_le_bytes([
            nonce[i * 4],
            nonce[i * 4 + 1],
            nonce[i * 4 + 2],
            nonce[i * 4 + 3],
        ]);
    }

    let mut working = state;
    for _ in 0..10 {
        chacha20_quarter_round(&mut working, 0, 4, 8, 12);
        chacha20_quarter_round(&mut working, 1, 5, 9, 13);
        chacha20_quarter_round(&mut working, 2, 6, 10, 14);
        chacha20_quarter_round(&mut working, 3, 7, 11, 15);
        chacha20_quarter_round(&mut working, 0, 5, 10, 15);
        chacha20_quarter_round(&mut working, 1, 6, 11, 12);
        chacha20_quarter_round(&mut working, 2, 7, 8, 13);
        chacha20_quarter_round(&mut working, 3, 4, 9, 14);
    }

    let mut block = [0u8; 64];
    for i in 0..16 {
        let val = working[i].wrapping_add(state[i]);
        block[i * 4..(i + 1) * 4].copy_from_slice(&val.to_le_bytes());
    }
    state.zeroize();
    working.zeroize();
    block
}

pub fn chacha20_encrypt_decrypt(
    key: &[u8; 32],
    initial_counter: u32,
    nonce: &[u8; 12],
    input: &[u8],
) -> Vec<u8> {
    let mut output = vec![0u8; input.len()];
    for (i, chunk) in input.chunks(64).enumerate() {
        let block_idx = u32::try_from(i)
            .ok()
            .and_then(|idx| initial_counter.checked_add(idx))
            .expect("ChaCha20 block counter overflow");
        let mut key_stream = chacha20_block(key, block_idx, nonce);
        for j in 0..chunk.len() {
            output[i * 64 + j] = chunk[j] ^ key_stream[j];
        }
        key_stream.zeroize();
    }
    output
}

pub fn poly1305_mac(key: &[u8; 32], message: &[u8]) -> [u8; 16] {
    use poly1305::{
        universal_hash::{KeyInit, UniversalHash},
        Poly1305,
    };

    let mut mac = Poly1305::new(key.into());
    mac.update_padded(message);
    mac.finalize().into()
}

pub fn chacha20_poly1305_encrypt(
    key: &[u8; 32],
    nonce: &[u8; 12],
    plaintext: &[u8],
    aad: &[u8],
) -> (Vec<u8>, [u8; 16]) {
    use chacha20poly1305::{
        aead::{Aead, KeyInit, Payload},
        ChaCha20Poly1305, Nonce,
    };

    let cipher = ChaCha20Poly1305::new(key.into());
    let mut output = cipher
        .encrypt(Nonce::from_slice(nonce), Payload { msg: plaintext, aad })
        .expect("ChaCha20-Poly1305 encryption should not fail for valid inputs");
    let tag_start = output.len() - 16;
    let tag: [u8; 16] = output[tag_start..]
        .try_into()
        .expect("AEAD tag is 16 bytes");
    output.truncate(tag_start);
    (output, tag)
}

pub fn chacha20_poly1305_decrypt(
    key: &[u8; 32],
    nonce: &[u8; 12],
    ciphertext: &[u8],
    tag: &[u8; 16],
    aad: &[u8],
) -> Result<Vec<u8>, &'static str> {
    use chacha20poly1305::{
        aead::{Aead, KeyInit, Payload},
        ChaCha20Poly1305, Nonce,
    };

    let cipher = ChaCha20Poly1305::new(key.into());
    let mut authenticated = Vec::with_capacity(ciphertext.len() + tag.len());
    authenticated.extend_from_slice(ciphertext);
    authenticated.extend_from_slice(tag);
    cipher
        .decrypt(
            Nonce::from_slice(nonce),
            Payload {
                msg: &authenticated,
                aad,
            },
        )
        .map_err(|_| "Poly1305 Authentication Tag Verification Failed - Ciphertext Damaged or Tampered")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_generate_nonce_96_uses_full_random_output() {
        let first = generate_nonce_96();
        let second = generate_nonce_96();

        assert_eq!(first.len(), 12);
        assert_eq!(second.len(), 12);
        assert_ne!(first, second, "independent AEAD nonce generations collided");
    }

    #[test]
    fn test_hex_strict_and_lenient() {
        assert_eq!(hex_to_bytes("0xab cd"), vec![0xab, 0xcd]);
        assert_eq!(hex_to_bytes("f"), vec![0x0f]);
        assert_eq!(hex_to_bytes("12x34"), vec![0x12]);
        assert!(hex_to_bytes_strict("zz").is_err());
        assert!(hex_to_bytes_strict("abc").is_err());
        assert_eq!(hex_to_bytes_strict("0x0102").unwrap(), vec![0x01, 0x02]);
    }

    #[test]
    fn test_x25519_key_exchange() {
        let (priv_a, pub_a) = generate_x25519_keypair();
        let (priv_b, pub_b) = generate_x25519_keypair();

        let shared_a = x25519_diffie_hellman(&priv_a, &pub_b);
        let shared_b = x25519_diffie_hellman(&priv_b, &pub_a);

        assert_eq!(shared_a, shared_b, "X25519 shared secret agreement failed");
    }

    #[test]
    fn test_rfc7748_x25519_vector() {
        let alice_priv_bytes = hex_to_bytes("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a");
        let mut alice_priv = [0u8; 32];
        alice_priv.copy_from_slice(&alice_priv_bytes);

        let mut base_point = [0u8; 32];
        base_point[0] = 9;

        let alice_pub = x25519_diffie_hellman(&alice_priv, &base_point);
        assert_eq!(bytes_to_hex(&alice_pub), "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a");

        let bob_priv_bytes = hex_to_bytes("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb");
        let mut bob_priv = [0u8; 32];
        bob_priv.copy_from_slice(&bob_priv_bytes);

        let bob_pub = x25519_diffie_hellman(&bob_priv, &base_point);
        assert_eq!(bytes_to_hex(&bob_pub), "de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f");

        let shared_alice = x25519_diffie_hellman(&alice_priv, &bob_pub);
        let shared_bob = x25519_diffie_hellman(&bob_priv, &alice_pub);
        assert_eq!(bytes_to_hex(&shared_alice), "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742");
        assert_eq!(shared_alice, shared_bob);
    }

    #[test]
    fn test_rfc5869_hkdf_sha256_vector() {
        let ikm = hex_to_bytes("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b");
        let salt = hex_to_bytes("000102030405060708090a0b0c");
        let info = hex_to_bytes("f0f1f2f3f4f5f6f7f8f9");
        let okm = hkdf_sha256(&salt, &ikm, &info, 42);
        assert_eq!(
            bytes_to_hex(&okm),
            "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
        );
    }

    #[test]
    fn test_rfc8439_chacha20_poly1305_vector() {
        let key_bytes = hex_to_bytes("808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f");
        let key: [u8; 32] = key_bytes
            .try_into()
            .expect("RFC 8439 test vector key must be 32 bytes");

        let nonce: [u8; 12] = hex_to_bytes("070000004041424344454647")
            .try_into()
            .expect("RFC 8439 test vector nonce must be 12 bytes");

        let plaintext = b"Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it.";
        let aad = hex_to_bytes("50515253c0c1c2c3c4c5c6c7");

        let (ciphertext, tag) = chacha20_poly1305_encrypt(&key, &nonce, plaintext, &aad);
        assert_eq!(bytes_to_hex(&tag), "1ae10b594f09e26a7e902ecbd0600691");

        let decrypted = chacha20_poly1305_decrypt(&key, &nonce, &ciphertext, &tag, &aad).unwrap();
        assert_eq!(decrypted, plaintext);
    }

    #[test]
    fn test_rfc8439_chacha20_block_function_vector() {
        let key: [u8; 32] = hex_to_bytes(
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f",
        )
        .try_into()
        .expect("RFC 8439 test vector key must be 32 bytes");

        let nonce: [u8; 12] = hex_to_bytes("000000090000004a00000000")
            .try_into()
            .expect("RFC 8439 test vector nonce must be 12 bytes");

        let block = chacha20_block(&key, 1, &nonce);
        assert_eq!(
            bytes_to_hex(&block),
            concat!(
                "10f1e7e4d13b5915500fdd1fa32071c4",
                "c7d1f4c733c068030422aa9ac3d46c4e",
                "d2826446079faa0914c2d705d98b02a2",
                "b5129cd1de164eb9cbd083e8a2503c4e"
            )
        );
    }

}