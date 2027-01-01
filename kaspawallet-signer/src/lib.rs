pub mod kcc20;
pub mod kaa;
pub mod native_wallet;
pub mod native_signer;
pub mod utxo_pagination;

use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};
use std::panic::{catch_unwind, AssertUnwindSafe};

use hmac::{Hmac, Mac};
use kaspa_hashes::{Hasher, TransactionSigningHashECDSA};
use crate::native_signer::NativeKaspaSigner;
use kaspa_wallet_core::tx::mass::calc_minimum_required_transaction_relay_fee;
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jbyteArray, jdouble, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use k256::elliptic_curve::ops::Reduce;
use k256::elliptic_curve::point::AffineCoordinates;
use k256::elliptic_curve::sec1::ToSec1Point;
use k256::{FieldBytes, ProjectivePoint, Scalar};
use sha2::Sha512;
use sha3::{Digest, Keccak256};
use unicode_normalization::UnicodeNormalization;
use zeroize::{Zeroize, ZeroizeOnDrop, Zeroizing};

#[cfg(target_os = "android")]
#[jni22::jni_mangle("com.example.network.NativeWalletSignerLibrary")]
pub fn nativeInitializeRustlsVerifier<'caller>(mut unowned_env: jni22::EnvUnowned<'caller>, _class: jni22::objects::JClass<'caller>, context: jni22::objects::JObject<'caller>) {
    use jni22::errors::ThrowRuntimeExAndDefault;
    unowned_env.with_env(|env| rustls_platform_verifier::android::init_with_env(env, context)).resolve::<ThrowRuntimeExAndDefault>();
}


const MAX_THREAT_FEED_BYTES: usize = 2 * 1024 * 1024;
const MAX_THREAT_FEED_ENTRIES: usize = 100_000;
const THREAT_FEED_MAX_AGE_SECS: u64 = 7 * 24 * 60 * 60;

#[derive(Clone)]
struct ThreatEntry {
    address: String,
    category: String,
    confidence: u8,
    cluster_id: Option<String>,
    source: String,
    evidence: Option<String>,
}

#[derive(Clone)]
struct ThreatSnapshot {
    updated_at: u64,
    expires_at: u64,
    entries: HashMap<String, ThreatEntry>,
}

static KASPA_THREAT_SNAPSHOT: OnceLock<Mutex<Option<ThreatSnapshot>>> = OnceLock::new();

fn threat_snapshot_store() -> &'static Mutex<Option<ThreatSnapshot>> {
    KASPA_THREAT_SNAPSHOT.get_or_init(|| Mutex::new(None))
}

fn unix_now() -> Result<u64, String> {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|duration| duration.as_secs())
        .map_err(|_| "System clock is before Unix epoch".to_string())
}

/// Install a locally supplied threat-intelligence snapshot.
/// Schema: {updated_at, expires_at, entries:[{address,category,confidence,cluster_id?,source,evidence?}]}.
/// The caller MUST authenticate the feed before passing it here; this parser does not
/// treat arbitrary network JSON as trusted intelligence.
fn install_threat_snapshot(json: &str) -> Result<usize, String> {
    if json.len() > MAX_THREAT_FEED_BYTES {
        return Err("Threat-intelligence feed exceeds 2 MiB".into());
    }
    let root: serde_json::Value = serde_json::from_str(json)
        .map_err(|_| "Malformed threat-intelligence JSON".to_string())?;
    let updated_at = root.get("updated_at").and_then(serde_json::Value::as_u64)
        .ok_or_else(|| "Threat feed is missing updated_at".to_string())?;
    let expires_at = root.get("expires_at").and_then(serde_json::Value::as_u64)
        .ok_or_else(|| "Threat feed is missing expires_at".to_string())?;
    let now = unix_now()?;
    if updated_at > now.saturating_add(300) || expires_at <= now
        || expires_at <= updated_at || expires_at.saturating_sub(updated_at) > THREAT_FEED_MAX_AGE_SECS {
        return Err("Threat feed timestamps are invalid, expired, or exceed the seven-day freshness limit".into());
    }
    let rows = root.get("entries").and_then(serde_json::Value::as_array)
        .ok_or_else(|| "Threat feed entries must be an array".to_string())?;
    if rows.len() > MAX_THREAT_FEED_ENTRIES {
        return Err("Threat feed contains too many entries".into());
    }
    let mut entries = HashMap::with_capacity(rows.len());
    for row in rows {
        let address = row.get("address").and_then(serde_json::Value::as_str)
            .ok_or_else(|| "Threat entry is missing address".to_string())?
            .trim().to_ascii_lowercase();
        if address.len() > 128 || kaspa_addresses::Address::try_from(address.as_str()).is_err() {
            return Err("Threat feed contains an invalid Kaspa address".into());
        }
        let category = row.get("category").and_then(serde_json::Value::as_str)
            .ok_or_else(|| "Threat entry is missing category".to_string())?.to_ascii_lowercase();
        if !matches!(category.as_str(), "phishing" | "scam" | "sanctioned") {
            return Err("Threat entry category must be phishing, scam, or sanctioned".into());
        }
        let confidence = row.get("confidence").and_then(serde_json::Value::as_u64)
            .filter(|value| *value <= 100)
            .ok_or_else(|| "Threat entry confidence must be between 0 and 100".to_string())? as u8;
        let source = row.get("source").and_then(serde_json::Value::as_str)
            .filter(|value| !value.trim().is_empty() && value.len() <= 256)
            .ok_or_else(|| "Threat entry requires a source label".to_string())?.to_string();
        let cluster_id = row.get("cluster_id").and_then(serde_json::Value::as_str)
            .filter(|value| !value.trim().is_empty() && value.len() <= 128)
            .map(str::to_string);
        let evidence = row.get("evidence").and_then(serde_json::Value::as_str)
            .filter(|value| value.len() <= 2048)
            .map(str::to_string);
        entries.insert(address.clone(), ThreatEntry {
            address, category, confidence, cluster_id, source, evidence
        });
    }
    let count = entries.len();
    *threat_snapshot_store().lock().map_err(|_| "Threat feed lock poisoned".to_string())? =
        Some(ThreatSnapshot { updated_at, expires_at, entries });
    Ok(count)
}

fn assess_threat_address(address: &str) -> Result<Option<ThreatEntry>, String> {
    let now = unix_now()?;
    let guard = threat_snapshot_store().lock().map_err(|_| "Threat feed lock poisoned".to_string())?;
    let Some(snapshot) = guard.as_ref() else { return Ok(None); };
    if now >= snapshot.expires_at || snapshot.updated_at > now.saturating_add(300) {
        return Ok(None);
    }
    Ok(snapshot.entries.get(&address.trim().to_ascii_lowercase()).cloned())
}

fn threat_feed_status() -> Result<&'static str, String> {
    let now = unix_now()?;
    let guard = threat_snapshot_store().lock().map_err(|_| "Threat feed lock poisoned".to_string())?;
    match guard.as_ref() {
        None => Ok("FEED_UNAVAILABLE"),
        Some(snapshot) if now >= snapshot.expires_at => Ok("FEED_EXPIRED"),
        Some(snapshot) if snapshot.updated_at > now.saturating_add(300) => Ok("FEED_INVALID_TIME"),
        Some(_) => Ok("FEED_READY"),
    }
}

type HmacSha512 = Hmac<Sha512>;

const KASPA_CHARSET: &[u8; 32] = b"qpzry9x8gf2tvdw0s3jn54khce6mua7l";
const SESSION_TTL: Duration = Duration::from_secs(300);
const MAX_ACTIVE_SESSIONS: usize = 64;

#[derive(Zeroize, ZeroizeOnDrop)]
struct SecretScalar32([u8; 32]);

enum SessionKind {
    Kaspa {
        scalar: SecretScalar32,
        pub_key: [u8; 32],
        #[allow(dead_code)]
        pub_key_hex: String,
        #[allow(dead_code)]
        address: String,
    },
    Evm {
        scalar: SecretScalar32,
        #[allow(dead_code)]
        address: String,
    },
}

impl Drop for SessionKind {
    fn drop(&mut self) {
        match self {
            SessionKind::Kaspa {
                scalar,
                pub_key,
                pub_key_hex,
                address,
            } => {
                scalar.zeroize();
                pub_key.zeroize();
                pub_key_hex.zeroize();
                address.zeroize();
            }
            SessionKind::Evm { scalar, address } => {
                scalar.zeroize();
                address.zeroize();
            }
        }
    }
}

struct EphemeralSession {
    created_at: Instant,
    kind: SessionKind,
}

static SESSIONS: OnceLock<Mutex<HashMap<i64, EphemeralSession>>> = OnceLock::new();

fn session_store() -> &'static Mutex<HashMap<i64, EphemeralSession>> {
    SESSIONS.get_or_init(|| Mutex::new(HashMap::new()))
}

/// Construct the official Generator SignerT adapter from a live native session.
/// Private key bytes never cross the Rust boundary.
pub fn signer_from_session(handle: i64) -> Result<NativeKaspaSigner, &'static str> {
    let store = session_store().lock().map_err(|_| "Native signer session store is unavailable")?;
    let session = store.get(&handle).ok_or("Native signer session is missing or expired")?;
    if session.created_at.elapsed() >= SESSION_TTL {
        drop(store);
        close_session(handle);
        return Err("Native signing session has expired");
    }
    match &session.kind {
        SessionKind::Kaspa { scalar, address, .. } => {
            let parsed_address = kaspa_addresses::Address::try_from(address.as_str())
                .map_err(|_| "Native signing session contains an invalid Kaspa address")?;
            let mut key = Zeroizing::new([0u8; 32]);
            key.copy_from_slice(&scalar.0);
            Ok(NativeKaspaSigner::new(parsed_address, *key))
        }
        SessionKind::Evm { .. } => Err("EVM session cannot sign a Kaspa transaction"),
    }
}

fn next_session_handle() -> Result<i64, &'static str> {
    let mut bytes = Zeroizing::new([0u8; 8]);
    getrandom::getrandom(bytes.as_mut()).map_err(|_| "OS CSPRNG unavailable for session handle")?;
    let val = (i64::from_le_bytes(*bytes) & i64::MAX).max(1);
    Ok(val)
}

fn prune_expired_sessions(map: &mut HashMap<i64, EphemeralSession>) {
    let now = Instant::now();
    map.retain(|_, session| now.duration_since(session.created_at) <= SESSION_TTL);
}

pub fn bytes_to_hex_lower(bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        use std::fmt::Write;
        let _ = write!(&mut out, "{:02x}", b);
    }
    out
}

fn hmac_sha512(key: &[u8], data: &[u8]) -> Result<Zeroizing<[u8; 64]>, &'static str> {
    let mut mac = HmacSha512::new_from_slice(key).map_err(|_| "HMAC-SHA512 key error")?;
    mac.update(data);
    let result = mac.finalize().into_bytes();
    let mut out = Zeroizing::new([0u8; 64]);
    out.copy_from_slice(&result);
    Ok(out)
}

fn mnemonic_to_seed(mnemonic: &str, passphrase: &str) -> Result<Zeroizing<[u8; 64]>, &'static str> {
    let collapsed = Zeroizing::new(
        mnemonic
            .trim()
            .split_whitespace()
            .collect::<Vec<_>>()
            .join(" "),
    );
    if collapsed.is_empty() {
        return Err("Wallet recovery phrase is unavailable");
    }
    let norm_mnemonic = Zeroizing::new(collapsed.nfkd().collect::<String>());
    let norm_passphrase = Zeroizing::new(passphrase.nfkd().collect::<String>());

    let mut salt = Zeroizing::new(Vec::with_capacity(8 + norm_passphrase.len()));
    salt.extend_from_slice(b"mnemonic");
    salt.extend_from_slice(norm_passphrase.as_bytes());

    let mut seed = Zeroizing::new([0u8; 64]);
    pbkdf2::pbkdf2_hmac::<Sha512>(norm_mnemonic.as_bytes(), &salt, 2048, seed.as_mut());
    Ok(seed)
}

fn derive_secp256k1_bip32_scalar(
    seed: &[u8; 64],
    path: &[u32],
) -> Result<Zeroizing<[u8; 32]>, &'static str> {
    let master = hmac_sha512(b"Bitcoin seed", seed)?;
    let mut k = Zeroizing::new(<Scalar as Reduce<k256::U256>>::reduce(&k256::U256::from_be_slice(&master[..32])));
    let mut chain_code = Zeroizing::new([0u8; 32]);
    chain_code.copy_from_slice(&master[32..64]);

    let mut data = Zeroizing::new([0u8; 37]);
    for &idx in path {
        data.fill(0);
        if (idx & 0x8000_0000) != 0 {
            let k_bytes = Zeroizing::new(k.to_bytes());
            data[0] = 0x00;
            data[1..33].copy_from_slice(k_bytes.as_slice());
        } else {
            let pub_point = (ProjectivePoint::GENERATOR * *k).to_affine();
            let encoded = pub_point.to_sec1_point(true);
            let encoded_bytes = encoded.as_bytes();
            if encoded_bytes.len() != 33 {
                return Err("Invalid compressed public key length during BIP-32 derivation");
            }
            data[..33].copy_from_slice(encoded_bytes);
        }
        data[33..37].copy_from_slice(&idx.to_be_bytes());

        let i = hmac_sha512(chain_code.as_ref(), data.as_ref())?;
        let il = Zeroizing::new(<Scalar as Reduce<k256::U256>>::reduce(&k256::U256::from_be_slice(&i[..32])));
        *k += *il;
        chain_code.copy_from_slice(&i[32..64]);
    }

    if bool::from(k.is_zero()) {
        return Err("Derived secp256k1 private scalar is zero");
    }

    let mut scalar_bytes = Zeroizing::new([0u8; 32]);
    scalar_bytes.copy_from_slice(k.to_bytes().as_slice());
    Ok(scalar_bytes)
}

fn kaspa_polymod(prefix: &str, payload: &[u8]) -> u64 {
    let mut c: u64 = 1;
    for &ch in prefix.as_bytes() {
        let d = (ch & 0x1f) as u64;
        let c0 = (c >> 35) as u8;
        c = ((c & 0x07_ffff_ffff) << 5) ^ d;
        if (c0 & 0x01) != 0 { c ^= 0x98_f2bc_8e61; }
        if (c0 & 0x02) != 0 { c ^= 0x79_b76d_99e2; }
        if (c0 & 0x04) != 0 { c ^= 0xf3_3e5f_b3c4; }
        if (c0 & 0x08) != 0 { c ^= 0xae_2eab_e2a8; }
        if (c0 & 0x10) != 0 { c ^= 0x1e_4f43_e470; }
    }
    let c0 = (c >> 35) as u8;
    c = (c & 0x07_ffff_ffff) << 5;
    if (c0 & 0x01) != 0 { c ^= 0x98_f2bc_8e61; }
    if (c0 & 0x02) != 0 { c ^= 0x79_b76d_99e2; }
    if (c0 & 0x04) != 0 { c ^= 0xf3_3e5f_b3c4; }
    if (c0 & 0x08) != 0 { c ^= 0xae_2eab_e2a8; }
    if (c0 & 0x10) != 0 { c ^= 0x1e_4f43_e470; }

    for &b in payload {
        let d = (b & 0x1f) as u64;
        let c0 = (c >> 35) as u8;
        c = ((c & 0x07_ffff_ffff) << 5) ^ d;
        if (c0 & 0x01) != 0 { c ^= 0x98_f2bc_8e61; }
        if (c0 & 0x02) != 0 { c ^= 0x79_b76d_99e2; }
        if (c0 & 0x04) != 0 { c ^= 0xf3_3e5f_b3c4; }
        if (c0 & 0x08) != 0 { c ^= 0xae_2eab_e2a8; }
        if (c0 & 0x10) != 0 { c ^= 0x1e_4f43_e470; }
    }
    c ^ 1
}

fn convert_bits_8_to_5(data: &[u8]) -> Vec<u8> {
    let mut acc: u32 = 0;
    let mut bits: u32 = 0;
    let mut out = Vec::with_capacity((data.len() * 8 + 4) / 5);
    for &value in data {
        acc = (acc << 8) | (value as u32);
        bits += 8;
        while bits >= 5 {
            bits -= 5;
            out.push(((acc >> bits) & 0x1f) as u8);
        }
    }
    if bits > 0 {
        out.push(((acc << (5 - bits)) & 0x1f) as u8);
    }
    out
}

pub fn encode_kaspa_pubkey_address(pub_key32: &[u8; 32], prefix: &str) -> String {
    let mut version_and_payload = [0u8; 33];
    version_and_payload[0] = 0x00;
    version_and_payload[1..33].copy_from_slice(pub_key32);

    let payload_5 = convert_bits_8_to_5(&version_and_payload);
    let mut with_zero_checksum = vec![0u8; payload_5.len() + 8];
    with_zero_checksum[..payload_5.len()].copy_from_slice(&payload_5);
    let checksum = kaspa_polymod(prefix, &with_zero_checksum);

    let mut encoded = String::with_capacity(prefix.len() + 1 + payload_5.len() + 8);
    encoded.push_str(prefix);
    encoded.push(':');
    for b in payload_5 {
        encoded.push(KASPA_CHARSET[(b & 0x1f) as usize] as char);
    }
    for i in 0..8 {
        let idx = ((checksum >> (5 * (7 - i))) & 0x1f) as usize;
        encoded.push(KASPA_CHARSET[idx] as char);
    }
    encoded
}

/// Keyed RFC 7693 Blake2b-256 implementation for Kaspa PersonalMessageSigningHash.
pub fn blake2b_256(data: &[u8], key: &[u8]) -> Result<[u8; 32], &'static str> {
    const IV: [u64; 8] = [
        0x6a09_e667_f3bc_c908,
        0xbb67_ae85_84ca_a73b,
        0x3c6e_f372_fe94_f82b,
        0xa54f_f53a_5f1d_36f1,
        0x510e_527f_ade6_82d1,
        0x9b05_688c_2b3e_6c1f,
        0x1f83_d9ab_fb41_bd6b,
        0x5be0_cd19_137e_2179,
    ];
    const SIGMA: [[usize; 16]; 12] = [
        [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15],
        [14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3],
        [11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4],
        [7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8],
        [9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13],
        [2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9],
        [12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11],
        [13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10],
        [6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5],
        [10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0],
        [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15],
        [14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3],
    ];

    if key.len() > 64 {
        return Err("Blake2b key exceeds 64 bytes");
    }

    let mut h = IV;
    h[0] ^= 0x0101_0000 ^ ((key.len() as u64) << 8) ^ 32;
    let mut buf = [0u8; 128];
    let mut buf_len = 0usize;
    let mut t0 = 0u64;
    let mut t1 = 0u64;

    let compress = |h: &mut [u64; 8], block: &[u8; 128], t0: u64, t1: u64, is_last: bool| {
        let mut m = [0u64; 16];
        for i in 0..16 {
            let chunk: [u8; 8] = block[i * 8..(i + 1) * 8].try_into().unwrap();
            m[i] = u64::from_le_bytes(chunk);
        }
        let mut v = [0u64; 16];
        v[..8].copy_from_slice(h);
        v[8..].copy_from_slice(&IV);
        v[12] ^= t0;
        v[13] ^= t1;
        if is_last {
            v[14] ^= u64::MAX;
        }
        #[inline(always)]
        fn g(v: &mut [u64; 16], a: usize, b: usize, c: usize, d: usize, x: u64, y: u64) {
            v[a] = v[a].wrapping_add(v[b]).wrapping_add(x);
            v[d] = (v[d] ^ v[a]).rotate_right(32);
            v[c] = v[c].wrapping_add(v[d]);
            v[b] = (v[b] ^ v[c]).rotate_right(24);
            v[a] = v[a].wrapping_add(v[b]).wrapping_add(y);
            v[d] = (v[d] ^ v[a]).rotate_right(16);
            v[c] = v[c].wrapping_add(v[d]);
            v[b] = (v[b] ^ v[c]).rotate_right(63);
        }
        for s in SIGMA {
            g(&mut v, 0, 4, 8, 12, m[s[0]], m[s[1]]);
            g(&mut v, 1, 5, 9, 13, m[s[2]], m[s[3]]);
            g(&mut v, 2, 6, 10, 14, m[s[4]], m[s[5]]);
            g(&mut v, 3, 7, 11, 15, m[s[6]], m[s[7]]);
            g(&mut v, 0, 5, 10, 15, m[s[8]], m[s[9]]);
            g(&mut v, 1, 6, 11, 12, m[s[10]], m[s[11]]);
            g(&mut v, 2, 7, 8, 13, m[s[12]], m[s[13]]);
            g(&mut v, 3, 4, 9, 14, m[s[14]], m[s[15]]);
        }
        for i in 0..8 {
            h[i] ^= v[i] ^ v[i + 8];
        }
    };

    let mut feed = |chunk: &[u8]| {
        let mut off = 0usize;
        while off < chunk.len() {
            let space = 128 - buf_len;
            if chunk.len() - off > space {
                buf[buf_len..128].copy_from_slice(&chunk[off..off + space]);
                let (new_t0, ov) = t0.overflowing_add(128);
                t0 = new_t0;
                if ov {
                    t1 = t1.wrapping_add(1);
                }
                compress(&mut h, &buf, t0, t1, false);
                buf_len = 0;
                off += space;
            } else {
                let take = chunk.len() - off;
                buf[buf_len..buf_len + take].copy_from_slice(&chunk[off..chunk.len()]);
                buf_len += take;
                off += take;
            }
        }
    };

    if !key.is_empty() {
        let mut key_block = [0u8; 128];
        key_block[..key.len()].copy_from_slice(key);
        feed(&key_block);
    }
    feed(data);

    let (new_t0, ov) = t0.overflowing_add(buf_len as u64);
    t0 = new_t0;
    if ov {
        t1 = t1.wrapping_add(1);
    }
    buf[buf_len..128].fill(0);
    compress(&mut h, &buf, t0, t1, true);

    buf.zeroize();
    let mut out = [0u8; 32];
    for i in 0..4 {
        out[i * 8..(i + 1) * 8].copy_from_slice(&h[i].to_le_bytes());
    }
    h.zeroize();
    Ok(out)
}

fn derive_kaspa_materials(
    mnemonic: &str,
    passphrase: &str,
    prefix: &str,
) -> Result<(SecretScalar32, [u8; 32], String, String), &'static str> {
    if prefix.is_empty() || prefix.len() > 16 || !prefix.bytes().all(|b| b.is_ascii_lowercase()) {
        return Err("Invalid Kaspa CashAddr prefix");
    }
    let seed = mnemonic_to_seed(mnemonic, passphrase)?;
    let path = [
        0x8000_002c,
        0x8000_0000 | 111_111,
        0x8000_0000,
        0,
        0,
    ];
    let scalar_bytes = derive_secp256k1_bip32_scalar(&seed, &path)?;
    let mut scalar = Zeroizing::new(
        <Scalar as Reduce<k256::U256>>::reduce(&k256::U256::from_be_slice(scalar_bytes.as_slice())),
    );

    let affine = (ProjectivePoint::GENERATOR * *scalar).to_affine();
    if bool::from(affine.y_is_odd()) {
        *scalar = -*scalar;
    }

    let even_bytes = Zeroizing::new(scalar.to_bytes());
    let even_arr: [u8; 32] = even_bytes
        .as_slice()
        .try_into()
        .map_err(|_| "Unexpected scalar length")?;
    let mut even_zeroizing = Zeroizing::new(even_arr);

    let mut schnorr_field_bytes = Zeroizing::new(
        FieldBytes::try_from(even_zeroizing.as_slice())
            .map_err(|_| "Invalid BIP-340 private scalar length")?,
    );
    let signing_key = k256::schnorr::SigningKey::from_bytes(&*schnorr_field_bytes)
        .map_err(|_| "Failed to initialize BIP-340 Schnorr signing key")?;
    schnorr_field_bytes.zeroize();
    let pub_key: [u8; 32] = signing_key
        .verifying_key()
        .to_bytes()
        .as_slice()
        .try_into()
        .map_err(|_| "Unexpected Schnorr verifying key size")?;

    let pub_key_hex = bytes_to_hex_lower(&pub_key);
    let address = encode_kaspa_pubkey_address(&pub_key, prefix);
    let secret = SecretScalar32(*even_zeroizing);
    even_zeroizing.zeroize();
    Ok((secret, pub_key, pub_key_hex, address))
}

fn derive_evm_materials(
    mnemonic: &str,
    passphrase: &str,
) -> Result<(SecretScalar32, String), &'static str> {
    let seed = mnemonic_to_seed(mnemonic, passphrase)?;
    let path = [
        0x8000_002c,
        0x8000_003c,
        0x8000_0000,
        0,
        0,
    ];
    let scalar_bytes = derive_secp256k1_bip32_scalar(&seed, &path)?;
    let signing_key = k256::ecdsa::SigningKey::from_slice(scalar_bytes.as_slice())
        .map_err(|_| "Failed to initialize EVM secp256k1 signing key")?;
    let verifying_key = signing_key.verifying_key();
    let uncompressed = verifying_key.to_sec1_point(false);
    let uncompressed_bytes = uncompressed.as_bytes();
    if uncompressed_bytes.len() != 65 {
        return Err("Unexpected EVM uncompressed public key length");
    }
    let mut hasher = Keccak256::new();
    hasher.update(&uncompressed_bytes[1..65]);
    let digest = hasher.finalize();
    let address = format!("0x{}", bytes_to_hex_lower(&digest[12..32]));
    Ok((SecretScalar32(*scalar_bytes), address))
}

pub fn derive_kaspa_public_identity(
    mnemonic: &str,
    passphrase: &str,
    prefix: &str,
) -> Result<(String, String), &'static str> {
    let (secret, _pub_key, pub_key_hex, address) =
        derive_kaspa_materials(mnemonic, passphrase, prefix)?;
    drop(secret);
    Ok((pub_key_hex, address))
}

pub fn derive_evm_address(mnemonic: &str, passphrase: &str) -> Result<String, &'static str> {
    let (secret, address) = derive_evm_materials(mnemonic, passphrase)?;
    drop(secret);
    Ok(address)
}

pub fn open_kaspa_session(
    mnemonic: &str,
    passphrase: &str,
    prefix: &str,
    expected_pubkey_hex: Option<&str>,
) -> Result<(i64, String, String), &'static str> {
    let (secret, pub_key, pub_key_hex, address) =
        derive_kaspa_materials(mnemonic, passphrase, prefix)?;
    if let Some(expected) = expected_pubkey_hex {
        let norm_expected = expected
            .trim()
            .trim_start_matches("0x")
            .trim_start_matches("0X")
            .to_ascii_lowercase();
        if !norm_expected.is_empty() && norm_expected != pub_key_hex {
            drop(secret);
            return Err("Derived signing key does not match the active wallet identity");
        }
    }

    let handle = next_session_handle()?;
    let mut store = session_store()
        .lock()
        .map_err(|_| "Native signing store lock poisoned")?;
    prune_expired_sessions(&mut store);
    if store.len() >= MAX_ACTIVE_SESSIONS {
        drop(secret);
        return Err("Too many concurrent native signing sessions");
    }
    store.insert(
        handle,
        EphemeralSession {
            created_at: Instant::now(),
            kind: SessionKind::Kaspa {
                scalar: secret,
                pub_key,
                pub_key_hex: pub_key_hex.clone(),
                address: address.clone(),
            },
        },
    );
    Ok((handle, pub_key_hex, address))
}

pub fn open_evm_session(
    mnemonic: &str,
    passphrase: &str,
    expected_address: Option<&str>,
) -> Result<(i64, String), &'static str> {
    let (secret, address) = derive_evm_materials(mnemonic, passphrase)?;
    if let Some(expected) = expected_address {
        let trimmed = expected.trim();
        if !trimmed.is_empty() && !trimmed.eq_ignore_ascii_case(&address) {
            drop(secret);
            return Err("Derived EVM signing address does not match the active wallet");
        }
    }

    let handle = next_session_handle()?;
    let mut store = session_store()
        .lock()
        .map_err(|_| "Native signing store lock poisoned")?;
    prune_expired_sessions(&mut store);
    if store.len() >= MAX_ACTIVE_SESSIONS {
        drop(secret);
        return Err("Too many concurrent native signing sessions");
    }
    store.insert(
        handle,
        EphemeralSession {
            created_at: Instant::now(),
            kind: SessionKind::Evm {
                scalar: secret,
                address: address.clone(),
            },
        },
    );
    Ok((handle, address))
}

pub fn kaspa_sign_sighash(handle: i64, sighash32: &[u8]) -> Result<String, &'static str> {
    if sighash32.len() != 32 {
        return Err("Schnorr sighash must be exactly 32 bytes");
    }
    let mut store = session_store()
        .lock()
        .map_err(|_| "Native signing store lock poisoned")?;
    let had_handle = store.contains_key(&handle);
    prune_expired_sessions(&mut store);
    let session = match store.get(&handle) {
        Some(session) => session,
        None => {
            return Err(if had_handle {
                "Ephemeral signing session has expired and been scrubbed"
            } else {
                "Ephemeral signing session has already been closed and scrubbed"
            });
        }
    };
    let (scalar, pub_key) = match &session.kind {
        SessionKind::Kaspa { scalar, pub_key, .. } => (&scalar.0, pub_key),
        SessionKind::Evm { .. } => return Err("Handle does not refer to a Kaspa signing session"),
    };

    let mut schnorr_field_bytes = Zeroizing::new(
        FieldBytes::try_from(scalar.as_slice())
            .map_err(|_| "Invalid BIP-340 private scalar length")?,
    );
    let signing_key = k256::schnorr::SigningKey::from_bytes(&*schnorr_field_bytes)
        .map_err(|_| "Failed to reconstruct BIP-340 signing key")?;
    schnorr_field_bytes.zeroize();
    let mut aux_rand = Zeroizing::new([0u8; 32]);
    getrandom::getrandom(aux_rand.as_mut()).map_err(|_| "OS CSPRNG unavailable for BIP-340 nonce")?;
    let signature = signing_key
        .sign_raw(sighash32, &*aux_rand)
        .map_err(|_| "BIP-340 Schnorr signing failed")?;
    signing_key
        .verifying_key()
        .verify_raw(sighash32, &signature)
        .map_err(|_| "Local BIP-340 Schnorr self-verification failed")?;

    let sig_bytes = signature.to_bytes();
    if signing_key.verifying_key().to_bytes().as_slice() != pub_key {
        return Err("Schnorr verifying key invariant mismatch");
    }
    Ok(bytes_to_hex_lower(&sig_bytes))
}

/// Return the compressed SEC1 public key for the active Kaspa signing session.
/// This is used only by KCC-2 p2pkh-ecdsa/v1 witness construction.
pub fn kaspa_compressed_ecdsa_public_key(handle: i64) -> Result<String, &'static str> {
    use secp256k1::{PublicKey, SecretKey};
    let mut store = session_store().lock().map_err(|_| "Native signing store lock poisoned")?;
    let had_handle = store.contains_key(&handle);
    prune_expired_sessions(&mut store);
    let session = match store.get(&handle) {
        Some(session) => session,
        None => return Err(if had_handle {
            "Ephemeral signing session has expired and been scrubbed"
        } else {
            "Ephemeral signing session has already been closed and scrubbed"
        }),
    };
    let scalar = match &session.kind {
        SessionKind::Kaspa { scalar, .. } => &scalar.0,
        SessionKind::Evm { .. } => return Err("Handle does not refer to a Kaspa signing session"),
    };
    let secret = SecretKey::from_slice(scalar).map_err(|_| "Invalid native ECDSA private scalar")?;
    let public = PublicKey::from_secret_key(secp256k1::SECP256K1, &secret);
    Ok(bytes_to_hex_lower(&public.serialize()))
}

/// Sign a 32-byte KCC-2 ECDSA transaction sighash with the active native key.
/// Returns compact r||s (64 bytes); caller appends the KCC-2 SIGHASH_ALL byte.
pub fn kaspa_sign_ecdsa_sighash(handle: i64, sighash32: &[u8]) -> Result<String, &'static str> {
    use secp256k1::{Message, SecretKey};
    if sighash32.len() != 32 {
        return Err("ECDSA sighash must be exactly 32 bytes");
    }
    let mut store = session_store().lock().map_err(|_| "Native signing store lock poisoned")?;
    let had_handle = store.contains_key(&handle);
    prune_expired_sessions(&mut store);
    let session = match store.get(&handle) {
        Some(session) => session,
        None => return Err(if had_handle {
            "Ephemeral signing session has expired and been scrubbed"
        } else {
            "Ephemeral signing session has already been closed and scrubbed"
        }),
    };
    let scalar = match &session.kind {
        SessionKind::Kaspa { scalar, .. } => &scalar.0,
        SessionKind::Evm { .. } => return Err("Handle does not refer to a Kaspa signing session"),
    };
    let secret = SecretKey::from_slice(scalar).map_err(|_| "Invalid native ECDSA private scalar")?;
    // Rusty-Kaspa ECDSA signing hashes are domain-separated from Schnorr:
    // TransactionSigningHashECDSA(SchnorrTransactionSigningHash).
    let ecdsa_digest: [u8; 32] = TransactionSigningHashECDSA::hash(sighash32).into();
    let message = Message::from_digest_slice(&ecdsa_digest).map_err(|_| "Invalid ECDSA sighash")?;
    let signature = secp256k1::SECP256K1.sign_ecdsa(&message, &secret);
    let compact = signature.serialize_compact();
    let verified = secp256k1::SECP256K1.verify_ecdsa(&message, &signature, &secret.public_key(secp256k1::SECP256K1));
    verified.map_err(|_| "Local ECDSA signature self-verification failed")?;
    Ok(bytes_to_hex_lower(&compact))
}

pub fn kaspa_sign_personal_message(handle: i64, message: &[u8]) -> Result<String, &'static str> {
    if message.len() > 1_048_576 {
        return Err("Personal message exceeds maximum length");
    }
    let hash = Zeroizing::new(blake2b_256(message, b"PersonalMessageSigningHash")?);
    kaspa_sign_sighash(handle, hash.as_ref())
}

pub fn evm_sign_raw_hash(handle: i64, hash32: &[u8]) -> Result<[u8; 65], &'static str> {
    if hash32.len() != 32 {
        return Err("EVM prehash must be exactly 32 bytes");
    }
    let mut store = session_store()
        .lock()
        .map_err(|_| "Native signing store lock poisoned")?;
    let had_handle = store.contains_key(&handle);
    prune_expired_sessions(&mut store);
    let session = match store.get(&handle) {
        Some(session) => session,
        None => {
            return Err(if had_handle {
                "Ephemeral EVM signing session has expired and been scrubbed"
            } else {
                "Ephemeral EVM signing session has already been closed"
            });
        }
    };
    let scalar = match &session.kind {
        SessionKind::Evm { scalar, .. } => &scalar.0,
        SessionKind::Kaspa { .. } => return Err("Handle does not refer to an EVM signing session"),
    };

    let signing_key = k256::ecdsa::SigningKey::from_slice(scalar)
        .map_err(|_| "Failed to reconstruct EVM signing key")?;
    let (signature, rec_id): (k256::ecdsa::Signature, k256::ecdsa::RecoveryId) =
        signing_key.sign_prehash_recoverable(hash32);

    let mut out = [0u8; 65];
    let sig_bytes = signature.to_bytes();
    out[..64].copy_from_slice(sig_bytes.as_slice());
    out[64] = 27u8.saturating_add(rec_id.to_byte());
    Ok(out)
}

pub fn evm_sign_prefixed_message(handle: i64, message: &[u8]) -> Result<[u8; 65], &'static str> {
    if message.len() > 1_048_576 {
        return Err("Prefixed message exceeds maximum length");
    }
    let mut hasher = Keccak256::new();
    let header = format!("\x19Ethereum Signed Message:\n{}", message.len());
    hasher.update(header.as_bytes());
    hasher.update(message);
    let mut digest = Zeroizing::new([0u8; 32]);
    digest.copy_from_slice(&hasher.finalize());
    evm_sign_raw_hash(handle, digest.as_ref())
}

pub fn close_session(handle: i64) -> bool {
    if let Ok(mut store) = session_store().lock() {
        prune_expired_sessions(&mut store);
        store.remove(&handle).is_some()
    } else {
        false
    }
}

// ============================================================================
// JNI Exports (CryptoUtils & EvmWalletEngine)
// ============================================================================

    fn read_zeroizing_utf8_bytes(env: &JNIEnv, input: &JByteArray) -> Result<Zeroizing<String>, &'static str> {
        if input.is_null() {
            return Err("Sensitive JNI byte array argument was null");
        }
        let mut raw = Zeroizing::new(
            env.convert_byte_array(input)
                .map_err(|_| "Failed to read sensitive UTF-8 byte buffer from JNI")?,
        );
        let owned = String::from_utf8(std::mem::take(&mut *raw))
            .map_err(|_| "Invalid UTF-8 encoding in sensitive byte buffer")?;
        Ok(Zeroizing::new(owned))
    }

    fn jni_result_string<E: std::fmt::Display>(
        env: &mut JNIEnv,
        res: std::result::Result<String, E>,
    ) -> jstring {
        let text = match res {
            Ok(payload) => format!("OK:{}", payload),
            Err(msg) => format!("ERR:{}", msg),
        };
        env.new_string(text)
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut())
    }

    /// Rusty-Kaspa v2.3.0 relay-fee floor for an already-computed consensus mass.
    /// Returns -1 for invalid input or an unrepresentable result.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeKaspaMinimumRelayFeeForMass(
        _env: JNIEnv,
        _class: JClass,
        mass: jlong,
    ) -> jlong {
        if mass < 0 {
            return -1;
        }
        let fee = calc_minimum_required_transaction_relay_fee(mass as u64);
        jlong::try_from(fee).unwrap_or(-1)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeDeriveKaspaPublicIdentity(
        mut env: JNIEnv,
        _class: JClass,
        mnemonic_bytes: JByteArray,
        passphrase_bytes: JByteArray,
        prefix: JString,
    ) -> jstring {
        let mnemonic = match read_zeroizing_utf8_bytes(&env, &mnemonic_bytes) {
            Ok(m) => m,
            Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let passphrase = match read_zeroizing_utf8_bytes(&env, &passphrase_bytes) {
            Ok(p) => p,
            Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let prefix_str: String = if prefix.is_null() {
            "kaspa".to_string()
        } else {
            env.get_string(&prefix)
                .map(|s| s.into())
                .unwrap_or_else(|_| "kaspa".to_string())
        };

        let res = derive_kaspa_public_identity(&mnemonic, &passphrase, &prefix_str)
            .map(|(pub_hex, addr)| format!("{}|{}", pub_hex, addr));
        jni_result_string(&mut env, res)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeOpenKaspaSigningSession(
        mut env: JNIEnv,
        _class: JClass,
        mnemonic_bytes: JByteArray,
        passphrase_bytes: JByteArray,
        prefix: JString,
        expected_pubkey_hex: JString,
    ) -> jstring {
        let mnemonic = match read_zeroizing_utf8_bytes(&env, &mnemonic_bytes) {
            Ok(m) => m,
            Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let passphrase = match read_zeroizing_utf8_bytes(&env, &passphrase_bytes) {
            Ok(p) => p,
            Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let prefix_str: String = if prefix.is_null() {
            "kaspa".to_string()
        } else {
            env.get_string(&prefix)
                .map(|s| s.into())
                .unwrap_or_else(|_| "kaspa".to_string())
        };
        let expected_opt: Option<String> = if expected_pubkey_hex.is_null() {
            None
        } else {
            env.get_string(&expected_pubkey_hex).ok().map(|s| s.into())
        };

        let res = open_kaspa_session(&mnemonic, &passphrase, &prefix_str, expected_opt.as_deref())
            .map(|(handle, pub_hex, addr)| format!("{}|{}|{}", handle, pub_hex, addr));
        jni_result_string(&mut env, res)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeKaspaSignSighash(
        mut env: JNIEnv,
        _class: JClass,
        handle: jlong,
        sighash32: JByteArray,
    ) -> jstring {
        if sighash32.is_null() {
            return jni_result_string(&mut env, Err("Sighash byte array cannot be null"));
        }
        let bytes = match env.convert_byte_array(&sighash32) {
            Ok(b) => Zeroizing::new(b),
            Err(_) => return jni_result_string(&mut env, Err("Failed to read sighash bytes")),
        };
        let res = kaspa_sign_sighash(handle as i64, &bytes);
        jni_result_string(&mut env, res)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeKaspaCompressedEcdsaPublicKey(
        mut env: JNIEnv,
        _class: JClass,
        handle: jlong,
    ) -> jstring {
        jni_result_string(&mut env, kaspa_compressed_ecdsa_public_key(handle as i64))
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeKaspaSignEcdsaSighash(
        mut env: JNIEnv,
        _class: JClass,
        handle: jlong,
        sighash32: JByteArray,
    ) -> jstring {
        if sighash32.is_null() {
            return jni_result_string(&mut env, Err("ECDSA sighash cannot be null"));
        }
        let bytes = match env.convert_byte_array(&sighash32) {
            Ok(value) => Zeroizing::new(value),
            Err(_) => return jni_result_string(&mut env, Err("Unable to read ECDSA sighash")),
        };
        jni_result_string(&mut env, kaspa_sign_ecdsa_sighash(handle as i64, &bytes))
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeKaspaSignPersonalMessage(
        mut env: JNIEnv,
        _class: JClass,
        handle: jlong,
        message_bytes: JByteArray,
    ) -> jstring {
        if message_bytes.is_null() {
            return jni_result_string(&mut env, Err("Message byte array cannot be null"));
        }
        let bytes = match env.convert_byte_array(&message_bytes) {
            Ok(b) => Zeroizing::new(b),
            Err(_) => return jni_result_string(&mut env, Err("Failed to read message bytes")),
        };
        let res = kaspa_sign_personal_message(handle as i64, &bytes);
        jni_result_string(&mut env, res)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativePrewarmKaspaTransferSession(
        mut env: JNIEnv,
        _class: JClass,
        network_id: JString,
        sender_address: JString,
    ) -> jstring {
        let network_id: String = match env.get_string(&network_id) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid network id JNI string for prewarm")),
        };
        let sender_address: String = match env.get_string(&sender_address) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid sender address JNI string for prewarm")),
        };
        let result = catch_unwind(AssertUnwindSafe(|| {
            crate::native_wallet::prewarm_transfer_session(&network_id, &sender_address)
                .map(|_| "READY".to_string())
        }))
        .unwrap_or_else(|_| Err("Native Kaspa session prewarm panicked".to_string()));
        jni_result_string(&mut env, result)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeInstallKaspaThreatFeed(
        mut env: JNIEnv,
        _class: JClass,
        feed_json: JString,
    ) -> jstring {
        let feed_json: String = match env.get_string(&feed_json) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid threat-feed JNI string")),
        };
        let result = catch_unwind(AssertUnwindSafe(|| {
            install_threat_snapshot(&feed_json).map(|count| format!("INSTALLED|{count}"))
        })).unwrap_or_else(|_| Err("Threat-feed installation panicked".to_string()));
        jni_result_string(&mut env, result)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeAssessKaspaThreatAddress(
        mut env: JNIEnv,
        _class: JClass,
        recipient: JString,
    ) -> jstring {
        let recipient: String = match env.get_string(&recipient) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid recipient JNI string")),
        };
        let recipient = recipient.trim().to_ascii_lowercase();
        if kaspa_addresses::Address::try_from(recipient.as_str()).is_err() {
            return jni_result_string(&mut env, Err("Recipient is not a valid Kaspa address"));
        }
        let result = catch_unwind(AssertUnwindSafe(|| {
            match assess_threat_address(&recipient)? {
                Some(entry) => Ok(format!(
                    "MATCH|{}|{}|{}|{}|{}",
                    entry.category,
                    entry.confidence,
                    entry.cluster_id.unwrap_or_default(),
                    entry.source,
                    entry.evidence.unwrap_or_default()
                )),
                None => Ok(format!("NO_MATCH|{}", threat_feed_status()?)),
            }
        })).unwrap_or_else(|_| Err("Threat assessment panicked".to_string()));
        jni_result_string(&mut env, result)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeAssessKaspaRecipientHistory(
        mut env: JNIEnv,
        _class: JClass,
        recipient: JString,
        history_json: JString,
    ) -> jstring {
        let recipient: String = match env.get_string(&recipient) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid recipient JNI string")),
        };
        let history_json: String = match env.get_string(&history_json) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid transaction-history JNI string")),
        };
        let recipient = recipient.trim().to_ascii_lowercase();
        if kaspa_addresses::Address::try_from(recipient.as_str()).is_err() {
            return jni_result_string(&mut env, Err("Recipient is not a valid Kaspa address"));
        }
        let parsed: serde_json::Value = match serde_json::from_str(&history_json) {
            Ok(value) => value,
            Err(_) => return jni_result_string(&mut env, Err("Malformed local transaction history")),
        };
        let rows = match parsed.as_array() {
            Some(rows) if rows.len() <= 5000 => rows,
            _ => return jni_result_string(&mut env, Err("Transaction history must be an array of at most 5,000 addresses")),
        };
        let mut matches = 0usize;
        for row in rows {
            let address = match row.as_str() {
                Some(value) => value.trim().to_ascii_lowercase(),
                None => return jni_result_string(&mut env, Err("Transaction history contains a non-string address")),
            };
            if address.len() > 128 {
                return jni_result_string(&mut env, Err("Transaction history contains an oversized address"));
            }
            if address == recipient { matches += 1; }
        }
        // History is evidence of prior interaction, not a safety verdict.
        let (score, level) = if matches == 0 { (55u8, "FIRST_SEEN") }
            else if matches == 1 { (25u8, "SEEN_ONCE") }
            else { (10u8, "FREQUENTLY_USED") };
        jni_result_string(&mut env, Ok(format!("{score}|{level}|{matches}")))
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeGenerateAndSubmitKaspaTransfer(
        mut env: JNIEnv,
        _class: JClass,
        handle: jlong,
        network_id: JString,
        recipient: JString,
        amount_sompi: jlong,
        fee_rate: jdouble,
    ) -> jstring {
        let network_id: String = match env.get_string(&network_id) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid network id JNI string")),
        };
        let recipient: String = match env.get_string(&recipient) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid recipient JNI string")),
        };
        if amount_sompi <= 0 {
            return jni_result_string(&mut env, Err("Transfer amount must be positive"));
        }
        if !fee_rate.is_finite() || fee_rate <= 0.0 {
            return jni_result_string(&mut env, Err("Fee rate must be finite and positive"));
        }
        // Enforce recipient syntax and selected network at the native wallet boundary.
        // This is deliberately before signer creation, transaction construction and broadcast.
        let expected_prefix = match network_id.to_ascii_lowercase().as_str() {
            "mainnet" => "kaspa:",
            "testnet-10" | "testnet-11" => "kaspatest:",
            _ => return jni_result_string(&mut env, Err("Unsupported Kaspa network for recipient validation")),
        };
        let normalized_recipient = recipient.trim().to_ascii_lowercase();
        if !normalized_recipient.starts_with(expected_prefix) {
            return jni_result_string(&mut env, Err("Recipient address network does not match the selected wallet network"));
        }
        if kaspa_addresses::Address::try_from(normalized_recipient.as_str()).is_err() {
            return jni_result_string(&mut env, Err("Recipient is not a valid Kaspa address"));
        }
        // A high-confidence exact threat-feed match is blocked before signer access.
        // Missing or expired feeds are reported as unavailable by the assessment API;
        // they are not silently presented as a clean screening result.
        match assess_threat_address(&normalized_recipient) {
            Ok(Some(entry)) if entry.confidence >= 90 => {
                return jni_result_string(&mut env, Err(format!(
                    "Recipient blocked by local threat intelligence: {} (confidence {}%, source {}). Do not sign or broadcast.",
                    entry.category, entry.confidence, entry.source
                )));
            }
            Err(error) => return jni_result_string(&mut env, Err(error)),
            _ => {}
        }
        // A Rust panic must never unwind across the JNI ABI: doing so aborts
        // the Android process and looks like an unexplained force-close. Convert
        // any panic from the native generator/RPC stack into a normal send error.
        let result = catch_unwind(AssertUnwindSafe(|| {
            match signer_from_session(handle as i64) {
                Ok(signer) => crate::native_wallet::generate_and_submit(
                    signer,
                    &network_id,
                    &recipient,
                    amount_sompi as u64,
                    fee_rate as f64,
                )
                .map(|(txid, fees, mass)| format!("{txid}|{fees}|{mass}")),
                Err(error) => Err(error.to_string()),
            }
        }))
        .unwrap_or_else(|payload| {
            // Preserve the panic's actual diagnostic. Hiding it behind a generic
            // "internal panic" made RPC, generator and signer faults indistinguishable.
            let detail = payload.downcast_ref::<&str>()
                .map(|message| (*message).to_string())
                .or_else(|| payload.downcast_ref::<String>().cloned())
                .unwrap_or_else(|| "non-string panic payload".to_string());
            Err(format!(
                "Native Kaspa transaction pipeline panicked: {detail}. No success was reported; check transaction history before retrying."
            ))
        });
        jni_result_string(&mut env, result)
    }


    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeCompoundKaspaUtxos(
        mut env: JNIEnv,
        _class: JClass,
        handle: jlong,
        network_id: JString,
        fee_rate: jdouble,
    ) -> jstring {
        let network_id: String = match env.get_string(&network_id) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid network id JNI string")),
        };
        if !fee_rate.is_finite() || fee_rate <= 0.0 {
            return jni_result_string(&mut env, Err("Fee rate must be finite and positive"));
        }
        let result = match signer_from_session(handle as i64) {
            Ok(signer) => crate::native_wallet::compound_and_submit(signer, &network_id, fee_rate as f64)
                .map(|(txid, fees, mass, inputs, output_sompi)| format!("{txid}|{fees}|{mass}|{inputs}|{output_sompi}")),
            Err(error) => Err(error.to_string()),
        };
        jni_result_string(&mut env, result)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativePrepareFullBalanceTransfer(
        mut env: JNIEnv, _class: JClass, handle: jlong,
        network_id: JString, recipient: JString, fee_rate: jdouble,
    ) -> jstring {
        let network_id: String = match env.get_string(&network_id) {
            Ok(v) => v.into(), Err(_) => return jni_result_string(&mut env, Err("Invalid network id")),
        };
        let recipient: String = match env.get_string(&recipient) {
            Ok(v) => v.into(), Err(_) => return jni_result_string(&mut env, Err("Invalid recipient address")),
        };
        if !fee_rate.is_finite() || fee_rate <= 0.0 {
            return jni_result_string(&mut env, Err("Fee rate must be finite and positive"));
        }
        let result = match signer_from_session(handle as i64) {
            Ok(signer) => crate::native_wallet::prepare_full_balance(signer, &network_id, &recipient, fee_rate as f64)
                .map(|(id, txid, amount, fees, mass, inputs)| format!("{id}|{txid}|{amount}|{fees}|{mass}|{inputs}")),
            Err(error) => Err(error.to_string()),
        };
        jni_result_string(&mut env, result)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeSubmitPreparedFullBalance(
        mut env: JNIEnv, _class: JClass, prepared_id: jlong,
    ) -> jstring {
        jni_result_string(&mut env, crate::native_wallet::submit_prepared_full_balance(prepared_id as u64))
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeCancelPreparedFullBalance(
        _env: JNIEnv, _class: JClass, prepared_id: jlong,
    ) -> jboolean {
        match crate::native_wallet::cancel_prepared_full_balance(prepared_id as u64) {
            Ok(()) => JNI_TRUE,
            Err(_) => JNI_FALSE,
        }
    }

    /// End-to-end KCC-20 prepare: discover once, authenticate every supplied
    /// candidate outpoint through that discovery's retained node client, then
    /// construct/sign/register using that same discovery session. Rows are
    /// Candidate rows: txid|index|programHex. Continuation rows:
    /// state112ByteHex|tokenOutputSompi. Inputs and outputs are independent lists.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativePrepareKcc20(
        mut env: JNIEnv, _class: JClass, handle: jlong,
        network_id: JString, token_cell_addresses: JString, family_id: JByteArray,
        minimum_funding_sompi: jlong, fee_rate_sompi_per_gram: jlong,
        candidates: JString, successor_outputs: JString,
    ) -> jstring {
        let network_id: String = match env.get_string(&network_id) {
            Ok(v) => v.into(), Err(_) => return jni_result_string(&mut env, Err("Invalid KCC-20 network id")),
        };
        let token_cell_addresses: String = match env.get_string(&token_cell_addresses) {
            Ok(v) => v.into(), Err(_) => return jni_result_string(&mut env, Err("Invalid KCC-20 cell-address list")),
        };
        let candidates: String = match env.get_string(&candidates) {
            Ok(v) => v.into(), Err(_) => return jni_result_string(&mut env, Err("Invalid KCC-20 candidate payload")),
        };
        let successor_outputs: String = match env.get_string(&successor_outputs) {
            Ok(v) => v.into(), Err(_) => return jni_result_string(&mut env, Err("Invalid KCC-20 continuation-output payload")),
        };
        if minimum_funding_sompi <= 0 || fee_rate_sompi_per_gram <= 0 {
            return jni_result_string(&mut env, Err("KCC-20 funding reserve and fee rate must be positive"));
        }
        let family = match env.convert_byte_array(family_id) {
            Ok(v) if v.len() == 32 => v,
            _ => return jni_result_string(&mut env, Err("KIP-20 family ID must be exactly 32 bytes")),
        };
        let family_hash = kaspa_hashes::Hash::from_bytes(
            family.as_slice().try_into().expect("validated 32-byte family id")
        );
        let signer = match signer_from_session(handle as i64) {
            Ok(v) => v, Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        fn decode_hex(value: &str, field: &str) -> Result<Vec<u8>, String> {
            if value.is_empty() || value.len() % 2 != 0 {
                return Err(format!("Invalid {field} hex length"));
            }
            let mut out = Vec::with_capacity(value.len() / 2);
            for i in (0..value.len()).step_by(2) {
                out.push(u8::from_str_radix(&value[i..i + 2], 16)
                    .map_err(|_| format!("Invalid {field} hex encoding"))?);
            }
            Ok(out)
        }
        let result = match crate::native_wallet::discover_kcc20_spend_inputs(
            &signer, &network_id, &token_cell_addresses, family_hash,
            minimum_funding_sompi as u64,
        ) {
            Err(error) => Err(error),
            Ok(discovery) => {
                let authenticated_result = (|| -> Result<_, String> {
                    let mut authenticated = Vec::new();
                    let mut seen = std::collections::HashSet::new();
                    for row in candidates.lines().filter(|line| !line.trim().is_empty()) {
                        let fields: Vec<_> = row.split('|').collect();
                        if fields.len() != 4 {
                            return Err("Candidate row must contain txid, index, cell address and reference program".into());
                        }
                        let index: u32 = fields[1].parse()
                            .map_err(|_| "Invalid KCC-20 candidate output index".to_string())?;
                        if !seen.insert((fields[0].to_ascii_lowercase(), index)) {
                            return Err("Duplicate KCC-20 candidate outpoint".into());
                        }
                        let program = decode_hex(fields[3], "reference program")?;
                        authenticated.push(discovery.authenticate_reference_cell(
                            fields[2], fields[0], index, program, family_hash,
                        )?);
                    }
                    let mut next_states = Vec::new();
                    let mut output_values = Vec::new();
                    for row in successor_outputs.lines().filter(|line| !line.trim().is_empty()) {
                        let fields: Vec<_> = row.split('|').collect();
                        if fields.len() != 2 {
                            return Err("Continuation row must contain state112ByteHex and tokenOutputSompi".into());
                        }
                        let state_bytes = decode_hex(fields[0], "successor state")?;
                        next_states.push(crate::kcc20::decode_state(&state_bytes)
                            .map_err(|e| format!("Invalid successor KCC-20 state: {e:?}"))?);
                        output_values.push(fields[1].parse::<u64>()
                            .map_err(|_| "Invalid KCC-20 token output KAS value".to_string())?);
                    }
                    if authenticated.is_empty() || next_states.is_empty() || next_states.len() != output_values.len() {
                        return Err("KCC-20 inputs and continuation outputs must both be non-empty and output rows complete".into());
                    }
                    let change_script = discovery.inputs.iter()
                        .find(|candidate| !candidate.is_token_cell)
                        .map(|candidate| candidate.input.entry.script_public_key.clone())
                        .ok_or_else(|| "Node discovery returned no ordinary funding input for change".to_string())?;
                    let params = kaspa_consensus_core::config::params::Params::from(discovery.network_id);
                    Ok((authenticated, next_states, output_values, change_script, params))
                })();
                match authenticated_result {
                    Err(error) => {
                        Err(error)
                    }
                    Ok((authenticated, next_states, output_values, change_script, params)) => {
                        crate::native_wallet::prepare_node_selected_kcc20_reference_transfer_from_discovery(
                            &signer, &token_cell_addresses, family_hash,
                            minimum_funding_sompi as u64, discovery, &authenticated,
                            &next_states, &output_values, change_script,
                            fee_rate_sompi_per_gram as u64, &params,
                        ).map(|(prepared_id, txid, fee, mass)| format!("{prepared_id}|{txid}|{fee}|{mass}"))
                    }
                }
            }
        };
        jni_result_string(&mut env, result)
    }

    /// Prepare a borrowed receive. The explicit leader outpoint selects the
    /// recipient's pre-existing token cell; borrow_handle is a native signer
    /// session for schemes 0x02/0x03 (zero for threshold scheme 0x01).
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativePrepareKcc20Borrow(
        mut env: JNIEnv, _class: JClass, handle: jlong, borrow_handle: jlong,
        network_id: JString, token_cell_addresses: JString, family_id: JByteArray,
        minimum_funding_sompi: jlong, fee_rate_sompi_per_gram: jlong,
        candidates: JString, successor_outputs: JString,
        leader_outpoint: JString, next_borrow_guard_hex: JString,
    ) -> jstring {
        let read_string = |env: &mut JNIEnv, value: &JString, field: &'static str|
            -> std::result::Result<String, String> {
            env.get_string(value).map(|v| v.into())
                .map_err(|_| format!("Invalid KCC-20 {field}"))
        };
        let network_id = match read_string(&mut env, &network_id, "network id") {
            Ok(v) => v, Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let token_cell_addresses = match read_string(&mut env, &token_cell_addresses, "cell-address list") {
            Ok(v) => v, Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let candidates = match read_string(&mut env, &candidates, "candidate payload") {
            Ok(v) => v, Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let successor_outputs = match read_string(&mut env, &successor_outputs, "continuation-output payload") {
            Ok(v) => v, Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let leader_outpoint = match read_string(&mut env, &leader_outpoint, "borrow leader outpoint") {
            Ok(v) => v, Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let next_borrow_guard_hex = match read_string(&mut env, &next_borrow_guard_hex, "next borrow guard") {
            Ok(v) => v, Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        if handle <= 0 || borrow_handle < 0 || minimum_funding_sompi <= 0 || fee_rate_sompi_per_gram <= 0 {
            return jni_result_string(&mut env, Err("Invalid KCC-20 borrow signer handle, funding reserve, or fee rate"));
        }
        let family = match env.convert_byte_array(family_id) {
            Ok(v) if v.len() == 32 => v,
            _ => return jni_result_string(&mut env, Err("KIP-20 family ID must be exactly 32 bytes")),
        };
        let family_hash = kaspa_hashes::Hash::from_bytes(
            family.as_slice().try_into().expect("validated 32-byte family id")
        );
        let signer = match signer_from_session(handle as i64) {
            Ok(v) => v, Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let borrow_signer = if borrow_handle > 0 {
            match signer_from_session(borrow_handle as i64) {
                Ok(v) => Some(v), Err(e) => return jni_result_string(&mut env, Err(e)),
            }
        } else { None };
        fn decode_hex_borrow(value: &str, field: &str) -> Result<Vec<u8>, String> {
            if value.len() % 2 != 0 { return Err(format!("Invalid {field} hex length")); }
            let mut out = Vec::with_capacity(value.len() / 2);
            for i in (0..value.len()).step_by(2) {
                out.push(u8::from_str_radix(&value[i..i + 2], 16)
                    .map_err(|_| format!("Invalid {field} hex encoding"))?);
            }
            Ok(out)
        }
        let leader_fields: Vec<_> = leader_outpoint.split('|').collect();
        if leader_fields.len() != 2 {
            return jni_result_string(&mut env, Err("Borrow leader must be identified by txid|outputIndex"));
        }
        let leader_index = match leader_fields[1].parse::<u32>() {
            Ok(v) => v, Err(_) => return jni_result_string(&mut env, Err("Invalid borrow leader output index")),
        };
        let next_guard_bytes = if next_borrow_guard_hex.is_empty() {
            None
        } else {
            match decode_hex_borrow(&next_borrow_guard_hex, "next borrow guard") {
                Ok(bytes) if bytes.len() == 32 => Some(bytes),
                _ => return jni_result_string(&mut env, Err("Next borrow guard must be empty or exactly 32 bytes")),
            }
        };
        let next_guard: Option<[u8; 32]> = next_guard_bytes.map(|v| {
            v.as_slice().try_into().expect("validated 32-byte next guard")
        });
        let result = match crate::native_wallet::discover_kcc20_spend_inputs(
            &signer, &network_id, &token_cell_addresses, family_hash,
            minimum_funding_sompi as u64,
        ) {
            Err(error) => Err(error),
            Ok(discovery) => {
                let prepared = (|| -> Result<String, String> {
                    let mut authenticated = Vec::new();
                    let mut seen = std::collections::HashSet::new();
                    for row in candidates.lines().filter(|line| !line.trim().is_empty()) {
                        let fields: Vec<_> = row.split('|').collect();
                        if fields.len() != 4 {
                            return Err("Borrow candidate row must contain txid, index, cell address and program".into());
                        }
                        let index = fields[1].parse::<u32>()
                            .map_err(|_| "Invalid KCC-20 candidate output index".to_string())?;
                        if !seen.insert((fields[0].to_ascii_lowercase(), index)) {
                            return Err("Duplicate KCC-20 candidate outpoint".into());
                        }
                        let program = decode_hex_borrow(fields[3], "reference program")?;
                        authenticated.push(discovery.authenticate_reference_cell(
                            fields[2], fields[0], index, program, family_hash,
                        )?);
                    }
                    let leader_position = authenticated.iter().position(|cell| {
                        cell.outpoint.transaction_id.to_string().eq_ignore_ascii_case(leader_fields[0])
                            && cell.outpoint.index == leader_index
                    }).ok_or_else(|| "Explicit borrow leader is not among the authenticated candidate cells".to_string())?;
                    authenticated.swap(0, leader_position);

                    let mut next_states = Vec::new();
                    let mut output_values = Vec::new();
                    for row in successor_outputs.lines().filter(|line| !line.trim().is_empty()) {
                        let fields: Vec<_> = row.split('|').collect();
                        if fields.len() != 2 {
                            return Err("Continuation row must contain state112ByteHex|tokenOutputSompi".into());
                        }
                        let bytes = decode_hex_borrow(fields[0], "successor state")?;
                        next_states.push(crate::kcc20::decode_state(&bytes)
                            .map_err(|e| format!("Invalid successor state: {e:?}"))?);
                        output_values.push(fields[1].parse::<u64>()
                            .map_err(|_| "Invalid token output KAS value".to_string())?);
                    }
                    if next_states.is_empty() || next_states.len() != output_values.len() {
                        return Err("Borrow continuation outputs must be non-empty and complete".into());
                    }
                    let change_script = discovery.inputs.iter().find(|candidate| !candidate.is_token_cell)
                        .map(|candidate| candidate.input.entry.script_public_key.clone())
                        .ok_or_else(|| "No ordinary funding input available for change".to_string())?;
                    let params = kaspa_consensus_core::config::params::Params::from(discovery.network_id);
                    crate::native_wallet::prepare_node_selected_kcc20_borrow_transfer_from_discovery(
                        &signer, borrow_signer.as_ref(), &token_cell_addresses, family_hash,
                        minimum_funding_sompi as u64, discovery, &authenticated,
                        &next_states, &output_values, next_guard, change_script,
                        fee_rate_sompi_per_gram as u64, &params,
                    ).map(|(id, txid, fee, mass)| format!("{id}|{txid}|{fee}|{mass}"))
                })();
                prepared
            }
        };
        jni_result_string(&mut env, result)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeReviewPreparedKcc20(
        mut env: JNIEnv, _class: JClass, prepared_id: jlong,
    ) -> jstring {
        if prepared_id <= 0 {
            return jni_result_string(&mut env, Err("Invalid KCC-20 prepared-session ID"));
        }
        jni_result_string(&mut env, crate::native_wallet::review_prepared_kcc20(prepared_id as u64))
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeSubmitPreparedKcc20(
        mut env: JNIEnv, _class: JClass, prepared_id: jlong,
    ) -> jstring {
        if prepared_id <= 0 {
            return jni_result_string(&mut env, Err("Invalid KCC-20 prepared-session ID"));
        }
        jni_result_string(&mut env, crate::native_wallet::submit_prepared_kcc20(prepared_id as u64))
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeCancelPreparedKcc20(
        mut env: JNIEnv, _class: JClass, prepared_id: jlong,
    ) -> jstring {
        if prepared_id <= 0 {
            return jni_result_string(&mut env, Err("Invalid KCC-20 prepared-session ID"));
        }
        jni_result_string(&mut env, crate::native_wallet::cancel_prepared_kcc20(prepared_id as u64).map(|_| "CANCELLED".to_string()))
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeCloseSigningSession(
        _env: JNIEnv,
        _class: JClass,
        handle: jlong,
    ) -> jboolean {
        if close_session(handle as i64) {
            JNI_TRUE
        } else {
            JNI_FALSE
        }
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeDeriveEvmAddress(
        mut env: JNIEnv,
        _class: JClass,
        mnemonic_bytes: JByteArray,
        passphrase_bytes: JByteArray,
    ) -> jstring {
        let mnemonic = match read_zeroizing_utf8_bytes(&env, &mnemonic_bytes) {
            Ok(m) => m,
            Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let passphrase = match read_zeroizing_utf8_bytes(&env, &passphrase_bytes) {
            Ok(p) => p,
            Err(e) => return jni_result_string(&mut env, Err(e)),
        };

        let res = derive_evm_address(&mnemonic, &passphrase);
        jni_result_string(&mut env, res)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeOpenEvmSigningSession(
        mut env: JNIEnv,
        _class: JClass,
        mnemonic_bytes: JByteArray,
        passphrase_bytes: JByteArray,
        expected_address: JString,
    ) -> jstring {
        let mnemonic = match read_zeroizing_utf8_bytes(&env, &mnemonic_bytes) {
            Ok(m) => m,
            Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let passphrase = match read_zeroizing_utf8_bytes(&env, &passphrase_bytes) {
            Ok(p) => p,
            Err(e) => return jni_result_string(&mut env, Err(e)),
        };
        let expected_opt: Option<String> = if expected_address.is_null() {
            None
        } else {
            env.get_string(&expected_address).ok().map(|s| s.into())
        };

        let res = open_evm_session(&mnemonic, &passphrase, expected_opt.as_deref())
            .map(|(handle, addr)| format!("{}|{}", handle, addr));
        jni_result_string(&mut env, res)
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeEvmSignPrefixedMessage(
        mut env: JNIEnv,
        _class: JClass,
        handle: jlong,
        message_bytes: JByteArray,
    ) -> jbyteArray {
        if message_bytes.is_null() {
            let _ = env.throw_new("java/lang/IllegalArgumentException", "Message byte array cannot be null");
            return std::ptr::null_mut();
        }
        let bytes = match env.convert_byte_array(&message_bytes) {
            Ok(b) => Zeroizing::new(b),
            Err(_) => {
                let _ = env.throw_new("java/lang/IllegalArgumentException", "Failed to read message bytes");
                return std::ptr::null_mut();
            }
        };
        match evm_sign_prefixed_message(handle as i64, &bytes) {
            Ok(sig) => env
                .byte_array_from_slice(&sig)
                .map(|a| a.into_raw())
                .unwrap_or(std::ptr::null_mut()),
            Err(msg) => {
                let _ = env.throw_new("java/lang/IllegalStateException", msg);
                std::ptr::null_mut()
            }
        }
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeEvmSignRawHash(
        mut env: JNIEnv,
        _class: JClass,
        handle: jlong,
        hash32: JByteArray,
    ) -> jbyteArray {
        if hash32.is_null() {
            let _ = env.throw_new("java/lang/IllegalArgumentException", "Hash byte array cannot be null");
            return std::ptr::null_mut();
        }
        let bytes = match env.convert_byte_array(&hash32) {
            Ok(b) => Zeroizing::new(b),
            Err(_) => {
                let _ = env.throw_new("java/lang/IllegalArgumentException", "Failed to read hash bytes");
                return std::ptr::null_mut();
            }
        };
        match evm_sign_raw_hash(handle as i64, &bytes) {
            Ok(sig) => env
                .byte_array_from_slice(&sig)
                .map(|a| a.into_raw())
                .unwrap_or(std::ptr::null_mut()),
            Err(msg) => {
                let _ = env.throw_new("java/lang/IllegalStateException", msg);
                std::ptr::null_mut()
            }
        }
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeCloseEvmSigningSession(
        _env: JNIEnv,
        _class: JClass,
        handle: jlong,
    ) -> jboolean {
        if close_session(handle as i64) {
            JNI_TRUE
        } else {
            JNI_FALSE
        }
    }


    /// Decode the canonical 112-byte KCC-20 state record in native Rust.
    /// Kotlin receives validated fields only; it never interprets covenant bytes.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeDecodeKcc20State(
        mut env: JNIEnv,
        _class: JClass,
        encoded_state: JByteArray,
    ) -> jstring {
        if encoded_state.is_null() {
            return jni_result_string(&mut env, Err("KCC-20 state bytes cannot be null"));
        }
        let bytes = match env.convert_byte_array(&encoded_state) {
            Ok(value) => value,
            Err(_) => return jni_result_string(&mut env, Err("Unable to read KCC-20 state bytes")),
        };
        let result = crate::kcc20::decode_state(&bytes)
            .map(|state| format!(
                "{}|{}|{}|{}|{}|{}",
                state.amount,
                bytes_to_hex_lower(&state.owner),
                state.owner_scheme,
                state.borrow_scheme,
                bytes_to_hex_lower(&state.borrow_guard),
                bytes_to_hex_lower(&state.extension_commitment),
            ))
            .map_err(|error| format!("Invalid KCC-20 state: {error:?}"));
        jni_result_string(&mut env, result)
    }

    /// Native KCC-20 reference-cell verification. Kotlin supplies only the
    /// candidate redeem program, node-returned P2SH script and covenant ID;
    /// private signing material never crosses this interface.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeVerifyKcc20ReferenceCell(
        mut env: JNIEnv,
        _class: JClass,
        program: JByteArray,
        script_public_key: JByteArray,
        family_id: JByteArray,
    ) -> jstring {
        let read = |env: &JNIEnv, array: &JByteArray| -> std::result::Result<Vec<u8>, &'static str> {
            if array.is_null() { return Err("KCC-20 verification argument is null"); }
            env.convert_byte_array(array).map_err(|_| "Failed to read KCC-20 verification bytes")
        };
        let program = match read(&env, &program) {
            Ok(value) => value,
            Err(error) => return jni_result_string(&mut env, Err(error)),
        };
        let script = match read(&env, &script_public_key) {
            Ok(value) => value,
            Err(error) => return jni_result_string(&mut env, Err(error)),
        };
        let family = match read(&env, &family_id) {
            Ok(value) if value.len() == 32 => value,
            _ => return jni_result_string(&mut env, Err("KIP-20 family ID must be exactly 32 bytes")),
        };
        let family_hash = kaspa_hashes::Hash::from_bytes(
            family.as_slice().try_into().expect("validated 32-byte family ID")
        );
        let spk = kaspa_consensus_core::tx::ScriptPublicKey::new(0, script.into());
        let node_entry = kaspa_consensus_core::utxo::utxo_entry::UtxoEntry::new(
            1, spk, 0, false, Some(family_hash)
        );
        let result = crate::kcc20::authenticate_reference_cell(&program, &node_entry, &family_hash)
            .map(|state| format!(
                "{}|{}|{}|{}|{}",
                state.amount,
                bytes_to_hex_lower(&state.owner),
                state.owner_scheme,
                state.borrow_scheme,
                bytes_to_hex_lower(&state.extension_commitment)
            ))
            .map_err(|_| "KCC-20 reference program, P2SH script or covenant ID authentication failed");
        jni_result_string(&mut env, result)
    }


    /// Returns node-selected, maturity-filtered KCC-20 token and funding inputs.
    /// Format per line: tokenFlag|txid|index|amount|daaScore|coinbase|covenantId
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeDiscoverKcc20SpendInputs(
        mut env: JNIEnv,
        _class: JClass,
        handle: jlong,
        network_id: JString,
        token_cell_address: JString,
        family_id: JByteArray,
        minimum_funding_sompi: jlong,
    ) -> jstring {
        let network_id: String = match env.get_string(&network_id) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid KCC-20 network ID")),
        };
        let token_cell_address: String = match env.get_string(&token_cell_address) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid KCC-20 cell address")),
        };
        if minimum_funding_sompi <= 0 {
            return jni_result_string(&mut env, Err("KCC-20 funding reserve must be positive"));
        }
        let family = match env.convert_byte_array(family_id) {
            Ok(value) if value.len() == 32 => value,
            _ => return jni_result_string(&mut env, Err("KIP-20 family ID must be 32 bytes")),
        };
        let family_hash = kaspa_hashes::Hash::from_bytes(
            family.as_slice().try_into().expect("validated family hash length")
        );
        let signer = match signer_from_session(handle as i64) {
            Ok(signer) => signer,
            Err(error) => return jni_result_string(&mut env, Err(error)),
        };
        let result = crate::native_wallet::discover_kcc20_spend_inputs(
            &signer, &network_id, &token_cell_address, family_hash, minimum_funding_sompi as u64
        ).map(|discovery| {
            let encoded = discovery.inputs.iter().map(|candidate| format!(
                "{}|{}|{}|{}|{}|{}|{}",
                if candidate.is_token_cell { 1 } else { 0 },
                candidate.input.outpoint.transaction_id,
                candidate.input.outpoint.index,
                candidate.input.entry.amount,
                candidate.input.entry.block_daa_score,
                if candidate.input.entry.is_coinbase { 1 } else { 0 },
                candidate.input.entry.covenant_id.map(|id| id.to_string()).unwrap_or_default()
            )).collect::<Vec<_>>().join("\n");
            encoded
        });
        jni_result_string(&mut env, result)
    }


    /// Fetch a live reference-cell outpoint from the selected Kaspa REST endpoint,
    /// authenticate its program against the REST-returned UTXO entry, and return
    /// the native-decoded KCC-20 state. No caller-supplied scriptPubKey or
    /// covenant ID is accepted as evidence.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_com_example_network_CryptoUtils_nativeFetchAndVerifyKcc20ReferenceCell(
        mut env: JNIEnv,
        _class: JClass,
        network_id: JString,
        token_cell_address: JString,
        transaction_id: JString,
        output_index: jlong,
        program: JByteArray,
        family_id: JByteArray,
    ) -> jstring {
        let network_id: String = match env.get_string(&network_id) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid KCC-20 network ID")),
        };
        let token_cell_address: String = match env.get_string(&token_cell_address) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid KCC-20 cell address")),
        };
        let transaction_id: String = match env.get_string(&transaction_id) {
            Ok(value) => value.into(),
            Err(_) => return jni_result_string(&mut env, Err("Invalid reference-cell transaction ID")),
        };
        if output_index < 0 || output_index > u32::MAX as jlong {
            return jni_result_string(&mut env, Err("Invalid reference-cell output index"));
        }
        let program = match env.convert_byte_array(&program) {
            Ok(value) if !value.is_empty() => value,
            _ => return jni_result_string(&mut env, Err("Reference-cell program is empty or unreadable")),
        };
        let family = match env.convert_byte_array(&family_id) {
            Ok(value) if value.len() == 32 => value,
            _ => return jni_result_string(&mut env, Err("KIP-20 family ID must be exactly 32 bytes")),
        };
        let family_hash = kaspa_hashes::Hash::from_bytes(
            family.as_slice().try_into().expect("validated 32-byte family ID")
        );
        let result = crate::native_wallet::verify_kcc20_reference_cell_from_node(
            &network_id,
            &token_cell_address,
            &transaction_id,
            output_index as u32,
            program,
            family_hash,
        ).map(|state| format!(
            "{}|{}|{}|{}|{}|{}",
            state.amount,
            bytes_to_hex_lower(&state.owner),
            state.owner_scheme,
            state.borrow_scheme,
            bytes_to_hex_lower(&state.borrow_guard),
            bytes_to_hex_lower(&state.extension_commitment),
        ));
        jni_result_string(&mut env, result)
    }

    #[cfg(test)]
    mod tests {
        use super::*;
        use k256::schnorr::VerifyingKey;

        const BIP39_TEST_MNEMONIC: &str =
            "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about";

        fn decode_hex_test(s: &str) -> Vec<u8> {
            (0..s.len())
                .step_by(2)
                .map(|i| u8::from_str_radix(&s[i..i + 2], 16).unwrap())
                .collect()
        }

        #[test]
        fn test_blake2b_256_vectors_match_rfc7693() {
            // Unkeyed BLAKE2b-256("abc") canonical RFC 7693 / reference vector
            let digest_abc = blake2b_256(b"abc", b"").unwrap();
            assert_eq!(
                bytes_to_hex_lower(&digest_abc),
                "bddd813c634239723171ef3fee98579b94964e3bb1cb3e427262c8c068d52319"
            );

            // Empty message with PersonalMessageSigningHash key still processes full key block cleanly
            let empty_personal = blake2b_256(b"", b"PersonalMessageSigningHash").unwrap();
            assert_ne!(empty_personal, [0u8; 32]);
        }

        #[test]
        fn test_secret_scalar_zeroizes_on_drop() {
            let mut secret = SecretScalar32([0x5a; 32]);
            secret.zeroize();
            assert_eq!(secret.0, [0u8; 32]);
        }

        #[test]
        fn test_official_rusty_kaspa_v230_relay_fee_floor() {
            assert_eq!(calc_minimum_required_transaction_relay_fee(0), 100_000);
            assert_eq!(calc_minimum_required_transaction_relay_fee(1), 100);
            assert_eq!(calc_minimum_required_transaction_relay_fee(1_200), 120_000);
        }

        #[test]
        fn test_kaspa_identity_matches_rusty_kaspa_standard_bip44_vector() {
            // Standard Kaspa receive path: m/44'/111111'/0'/0/0.
            // Fixed vector for the public BIP-39 test mnemonic (empty passphrase).
            let (public_key, address) =
                derive_kaspa_public_identity(BIP39_TEST_MNEMONIC, "", "kaspa").unwrap();
            assert_eq!(
                public_key,
                "1bacea84ca721c95d67ecace19bc499a77c03726bc8739af637bcd89abaaf058"
            );
            assert_eq!(
                address,
                "kaspa:qqd6e65yefepe9wk0m9vuxdufxd80sphy67gwwd0vdaumzdt4tc9s3qt0lqeh"
            );
        }

        #[test]
        fn test_kaspa_native_session_signs_and_zeroizes_on_close() {
            let (pub_hex, addr) = derive_kaspa_public_identity(BIP39_TEST_MNEMONIC, "", "kaspa").unwrap();
            assert_eq!(pub_hex.len(), 64);
            assert!(addr.starts_with("kaspa:q"));

            assert!(derive_kaspa_public_identity(BIP39_TEST_MNEMONIC, "", "BAD!").is_err());

            let (handle, session_pub_hex, session_addr) =
                open_kaspa_session(BIP39_TEST_MNEMONIC, "", "kaspa", Some(&pub_hex)).unwrap();
            assert_eq!(session_pub_hex, pub_hex);
            assert_eq!(session_addr, addr);

            let sighash = [0x42u8; 32];
            let sig_hex = kaspa_sign_sighash(handle, &sighash).unwrap();
            assert_eq!(sig_hex.len(), 128);

            let sig_bytes = decode_hex_test(&sig_hex);
            let pub_bytes = decode_hex_test(&pub_hex);
            let schnorr_pub_bytes = FieldBytes::try_from(pub_bytes.as_slice()).unwrap();
            let vk = VerifyingKey::from_bytes(&schnorr_pub_bytes).unwrap();
            let sig = k256::schnorr::Signature::try_from(sig_bytes.as_slice()).unwrap();
            vk.verify_raw(&sighash, &sig).unwrap();

            let personal_sig =
                kaspa_sign_personal_message(handle, b"Kaspa Browser Native Signer").unwrap();
            let personal_hash =
                blake2b_256(b"Kaspa Browser Native Signer", b"PersonalMessageSigningHash").unwrap();
            let personal_sig_bytes = decode_hex_test(&personal_sig);
            let p_sig = k256::schnorr::Signature::try_from(personal_sig_bytes.as_slice()).unwrap();
            vk.verify_raw(&personal_hash, &p_sig).unwrap();

            assert!(close_session(handle));
            assert!(!close_session(handle));
            assert!(kaspa_sign_sighash(handle, &sighash).is_err());
            assert!(kaspa_sign_personal_message(handle, b"retry").is_err());
        }

        #[test]
        fn test_evm_native_session_signs_recovers_and_closes() {
            let addr = derive_evm_address(BIP39_TEST_MNEMONIC, "").unwrap();
            assert_eq!(addr, "0x9858effd232b4033e47d90003d41ec34ecaeda94");

            assert!(open_evm_session(
                BIP39_TEST_MNEMONIC,
                "",
                Some("0x1111111111111111111111111111111111111111")
            )
            .is_err());

            let (handle, session_addr) =
                open_evm_session(BIP39_TEST_MNEMONIC, "", Some(&addr)).unwrap();
            assert_eq!(session_addr, addr);

            let sig65 = evm_sign_prefixed_message(handle, b"EVM Native Vault").unwrap();
            assert!(sig65[64] == 27 || sig65[64] == 28);

            let mut hasher = Keccak256::new();
            hasher.update(b"\x19Ethereum Signed Message:\n16EVM Native Vault");
            let digest = hasher.finalize();

            let rec_id = k256::ecdsa::RecoveryId::try_from(sig65[64] - 27).unwrap();
            let sig = k256::ecdsa::Signature::from_slice(&sig65[..64]).unwrap();
            let recovered_vk =
                k256::ecdsa::VerifyingKey::recover_from_prehash(&digest, &sig, rec_id).unwrap();
            let recovered_uncompressed = recovered_vk.to_sec1_point(false);
            let mut addr_hasher = Keccak256::new();
            addr_hasher.update(&recovered_uncompressed.as_bytes()[1..65]);
            let addr_digest = addr_hasher.finalize();
            assert_eq!(
                format!("0x{}", bytes_to_hex_lower(&addr_digest[12..32])),
                addr
            );

            assert!(close_session(handle));
            assert!(evm_sign_prefixed_message(handle, b"after close").is_err());
        }

        #[test]
        fn test_expired_sessions_are_removed_and_zeroized_on_signing_attempts() {
            let (kaspa_handle, _, _) =
                open_kaspa_session(BIP39_TEST_MNEMONIC, "", "kaspa", None).unwrap();
            let (evm_handle, _) =
                open_evm_session(BIP39_TEST_MNEMONIC, "", None).unwrap();

            {
                let mut store = session_store().lock().unwrap();
                let expired_at = Instant::now() - SESSION_TTL - Duration::from_secs(5);
                store.get_mut(&kaspa_handle).unwrap().created_at = expired_at;
                store.get_mut(&evm_handle).unwrap().created_at = expired_at;
            }

            let err_kaspa = kaspa_sign_sighash(kaspa_handle, &[0x11u8; 32]).unwrap_err();
            assert!(err_kaspa.contains("expired"));

            let store = session_store().lock().unwrap();
            assert!(!store.contains_key(&kaspa_handle));
            assert!(!store.contains_key(&evm_handle));
            drop(store);

            let err_evm = evm_sign_raw_hash(evm_handle, &[0x22u8; 32]).unwrap_err();
            assert!(err_evm.contains("already been closed") || err_evm.contains("expired"));
        }
    }
