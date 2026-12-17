use std::collections::{BTreeMap, BTreeSet, HashMap};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

use hmac::{Hmac, Mac};
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jbyteArray, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use k256::elliptic_curve::ops::Reduce;
use k256::elliptic_curve::point::AffineCoordinates;
use k256::elliptic_curve::sec1::ToSec1Point;
use k256::{FieldBytes, ProjectivePoint, Scalar};
use serde::Deserialize;
use serde_json::Value;
use sha2::{Sha256, Sha512};
use sha3::Keccak256;
use unicode_normalization::UnicodeNormalization;
use zeroize::{Zeroize, ZeroizeOnDrop, Zeroizing};

type HmacSha512 = Hmac<Sha512>;

const KASPA_CHARSET: &[u8; 32] = b"qpzry9x8gf2tvdw0s3jn54khce6mua7l";
const SESSION_TTL: Duration = Duration::from_secs(30);
const MAX_ACTIVE_SESSIONS: usize = 64;
const TICKET_TTL: Duration = Duration::from_secs(30);
const MAX_ACTIVE_TICKETS: usize = 128;

pub const OP_KASPA_TX: i32 = 1;
pub const OP_KASPA_PERSONAL_MSG: i32 = 2;
pub const OP_EVM_TX: i32 = 3;
pub const OP_EVM_PERSONAL_MSG: i32 = 4;
pub const OP_EVM_TYPED_DATA: i32 = 5;
pub const OP_EVM_ETH_MSG: i32 = 6;

const KASPA_SIGHASH_ALL: u8 = 0x01;
const KASPA_SIGHASH_NONE: u8 = 0x02;
const KASPA_SIGHASH_SINGLE: u8 = 0x04;
const KASPA_SIGHASH_ANYONECANPAY: u8 = 0x80;
const KASPA_SIGHASH_MASK: u8 = 0x07;

#[derive(Zeroize, ZeroizeOnDrop)]
struct SecretScalar32([u8; 32]);

enum SessionKind {
    Kaspa {
        scalar: SecretScalar32,
        pub_key: [u8; 32],
        pub_key_hex: String,
        address: String,
    },
    Evm {
        scalar: SecretScalar32,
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

struct AuthorizationTicket {
    created_at: Instant,
    op_type: i32,
    wallet_identity: String,
    network_id: String,
    review_hash: [u8; 32],
}

impl Drop for AuthorizationTicket {
    fn drop(&mut self) {
        self.wallet_identity.zeroize();
        self.network_id.zeroize();
        self.review_hash.zeroize();
    }
}

static SESSIONS: OnceLock<Mutex<HashMap<i64, EphemeralSession>>> = OnceLock::new();
static TICKETS: OnceLock<Mutex<HashMap<String, AuthorizationTicket>>> = OnceLock::new();

fn session_store() -> &'static Mutex<HashMap<i64, EphemeralSession>> {
    SESSIONS.get_or_init(|| Mutex::new(HashMap::new()))
}

fn ticket_store() -> &'static Mutex<HashMap<String, AuthorizationTicket>> {
    TICKETS.get_or_init(|| Mutex::new(HashMap::new()))
}

fn next_session_handle() -> Result<i64, &'static str> {
    let mut bytes = Zeroizing::new([0u8; 8]);
    getrandom::getrandom(bytes.as_mut()).map_err(|_| "OS CSPRNG unavailable for session handle")?;
    let val = (i64::from_le_bytes(*bytes) & i64::MAX).max(1);
    Ok(val)
}

fn next_ticket_token() -> Result<Zeroizing<String>, &'static str> {
    let mut bytes = Zeroizing::new([0u8; 32]);
    getrandom::getrandom(bytes.as_mut()).map_err(|_| "OS CSPRNG unavailable for authorization ticket")?;
    Ok(Zeroizing::new(bytes_to_hex_lower(bytes.as_ref())))
}

fn prune_expired_sessions(map: &mut HashMap<i64, EphemeralSession>) {
    let now = Instant::now();
    map.retain(|_, session| now.duration_since(session.created_at) <= SESSION_TTL);
}

fn prune_expired_tickets(map: &mut HashMap<String, AuthorizationTicket>) {
    let now = Instant::now();
    map.retain(|_, ticket| now.duration_since(ticket.created_at) <= TICKET_TTL);
}

fn normalize_wallet_identity(raw: &str) -> String {
    let trimmed = raw.trim();
    if (trimmed.starts_with("0x") || trimmed.starts_with("0X")) && trimmed.len() == 42 {
        return trimmed.to_ascii_lowercase();
    }
    trimmed
        .trim_start_matches("0x")
        .trim_start_matches("0X")
        .to_ascii_lowercase()
}

fn normalize_network_id(raw: &str) -> String {
    raw.trim().to_ascii_lowercase()
}

fn sha256_hash_slice(chunks: &[&[u8]]) -> [u8; 32] {
    let mut hasher = <Sha256 as sha2::Digest>::new();
    for chunk in chunks {
        sha2::Digest::update(&mut hasher, chunk);
    }
    let digest = sha2::Digest::finalize(hasher);
    let mut out = [0u8; 32];
    out.copy_from_slice(&digest);
    out
}

pub fn authorize_signing_operation(
    op_type: i32,
    wallet_identity: &str,
    network_id: &str,
    review_hash: &[u8],
) -> Result<Zeroizing<String>, &'static str> {
    if !(OP_KASPA_TX..=OP_EVM_ETH_MSG).contains(&op_type) {
        return Err("Unsupported signing operation type");
    }
    if review_hash.len() != 32 {
        return Err("Authorization review hash must be exactly 32 bytes");
    }
    let norm_identity = normalize_wallet_identity(wallet_identity);
    let norm_net = normalize_network_id(network_id);
    if norm_identity.is_empty() {
        return Err("Authorization wallet identity cannot be blank");
    }
    if norm_net.is_empty() {
        return Err("Authorization network ID cannot be blank");
    }

    let mut hash_arr = [0u8; 32];
    hash_arr.copy_from_slice(review_hash);
    let token = next_ticket_token()?;

    let mut store = ticket_store()
        .lock()
        .map_err(|_| "Authorization ticket store lock poisoned")?;
    prune_expired_tickets(&mut store);
    if store.len() >= MAX_ACTIVE_TICKETS {
        return Err("Too many pending signing authorization tickets");
    }
    store.insert(
        (*token).clone(),
        AuthorizationTicket {
            created_at: Instant::now(),
            op_type,
            wallet_identity: norm_identity,
            network_id: norm_net,
            review_hash: hash_arr,
        },
    );
    Ok(token)
}

pub fn revoke_authorization_ticket(ticket: &str) -> bool {
    let trimmed = ticket.trim();
    if trimmed.is_empty() {
        return false;
    }
    if let Ok(mut store) = ticket_store().lock() {
        prune_expired_tickets(&mut store);
        store.remove(trimmed).is_some()
    } else {
        false
    }
}

fn consume_authorization_ticket(
    ticket: &str,
    expected_op: i32,
    expected_wallet_identity: &str,
    expected_network_id: &str,
    expected_review_hash: &[u8; 32],
) -> Result<(), &'static str> {
    let trimmed = ticket.trim();
    if trimmed.is_empty() {
        return Err("Signing authorization ticket is required");
    }
    let mut store = ticket_store()
        .lock()
        .map_err(|_| "Authorization ticket store lock poisoned")?;

    let removed = store.remove(trimmed);
    prune_expired_tickets(&mut store);
    drop(store);

    let ticket_obj = match removed {
        Some(t) => t,
        None => return Err("Signing authorization ticket is invalid, expired, or already used"),
    };

    if Instant::now().duration_since(ticket_obj.created_at) > TICKET_TTL {
        return Err("Signing authorization ticket has expired");
    }
    if ticket_obj.op_type != expected_op {
        return Err("Authorization ticket does not match requested signing operation");
    }
    let norm_identity = normalize_wallet_identity(expected_wallet_identity);
    if ticket_obj.wallet_identity != norm_identity {
        return Err("Authorization ticket does not match active wallet identity");
    }
    let norm_net = normalize_network_id(expected_network_id);
    if norm_net.is_empty() || ticket_obj.network_id != norm_net {
        return Err("Authorization ticket does not match selected network");
    }
    let mut diff = 0u8;
    for i in 0..32 {
        diff |= ticket_obj.review_hash[i] ^ expected_review_hash[i];
    }
    if diff != 0 {
        return Err("Transaction or message changed after user approval (reviewHash mismatch)");
    }
    Ok(())
}

pub fn bytes_to_hex_lower(bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        use std::fmt::Write;
        let _ = write!(&mut out, "{:02x}", b);
    }
    out
}

fn decode_hex_str(raw: &str) -> Result<Vec<u8>, &'static str> {
    let clean = raw
        .trim()
        .trim_start_matches("0x")
        .trim_start_matches("0X");
    let compact: String = clean.chars().filter(|c| !c.is_whitespace()).collect();
    if compact.len() % 2 != 0 {
        return Err("Hex string must have an even number of characters");
    }
    let mut out = Vec::with_capacity(compact.len() / 2);
    let bytes = compact.as_bytes();
    for pair in bytes.chunks_exact(2) {
        let hi = match pair[0] {
            b'0'..=b'9' => pair[0] - b'0',
            b'a'..=b'f' => pair[0] - b'a' + 10,
            b'A'..=b'F' => pair[0] - b'A' + 10,
            _ => return Err("Invalid hexadecimal character"),
        };
        let lo = match pair[1] {
            b'0'..=b'9' => pair[1] - b'0',
            b'a'..=b'f' => pair[1] - b'a' + 10,
            b'A'..=b'F' => pair[1] - b'A' + 10,
            _ => return Err("Invalid hexadecimal character"),
        };
        out.push((hi << 4) | lo);
    }
    Ok(out)
}

fn decode_hex_32(raw: &str) -> Result<[u8; 32], &'static str> {
    let bytes = decode_hex_str(raw)?;
    if bytes.len() != 32 {
        return Err("Expected exactly 32 hex bytes");
    }
    let mut arr = [0u8; 32];
    arr.copy_from_slice(&bytes);
    Ok(arr)
}

fn decode_hex_20(raw: &str) -> Result<[u8; 20], &'static str> {
    let clean = raw.trim();
    if !(clean.starts_with("0x") || clean.starts_with("0X")) || clean.len() != 42 {
        return Err("Expected 20-byte 0x-prefixed EVM address");
    }
    let bytes = decode_hex_str(clean)?;
    if bytes.len() != 20 {
        return Err("Expected 20-byte EVM address");
    }
    let mut arr = [0u8; 20];
    arr.copy_from_slice(&bytes);
    Ok(arr)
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

/// Keyed RFC 7693 Blake2b-256 implementation for Kaspa hashes.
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
    let mut hasher = <Keccak256 as sha3::Digest>::new();
    sha3::Digest::update(&mut hasher, &uncompressed_bytes[1..65]);
    let digest = sha3::Digest::finalize(hasher);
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

fn read_kaspa_session_material(
    handle: i64,
) -> Result<(SecretScalar32, [u8; 32], String), &'static str> {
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
    match &session.kind {
        SessionKind::Kaspa {
            scalar,
            pub_key,
            pub_key_hex,
            ..
        } => Ok((SecretScalar32(scalar.0), *pub_key, pub_key_hex.clone())),
        SessionKind::Evm { .. } => Err("Handle does not refer to a Kaspa signing session"),
    }
}

fn read_evm_session_material(handle: i64) -> Result<(SecretScalar32, String), &'static str> {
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
    match &session.kind {
        SessionKind::Evm { scalar, address } => Ok((SecretScalar32(scalar.0), address.clone())),
        SessionKind::Kaspa { .. } => Err("Handle does not refer to an EVM signing session"),
    }
}

fn sign_kaspa_schnorr_with_scalar(
    scalar: &[u8; 32],
    pub_key: &[u8; 32],
    sighash32: &[u8],
) -> Result<String, &'static str> {
    if sighash32.len() != 32 {
        return Err("Schnorr sighash must be exactly 32 bytes");
    }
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

fn sign_evm_prehash_with_scalar(scalar: &[u8; 32], hash32: &[u8]) -> Result<[u8; 65], &'static str> {
    if hash32.len() != 32 {
        return Err("EVM prehash must be exactly 32 bytes");
    }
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

#[allow(dead_code)]
fn kaspa_sign_sighash(handle: i64, sighash32: &[u8]) -> Result<String, &'static str> {
    let (scalar, pub_key, _) = read_kaspa_session_material(handle)?;
    sign_kaspa_schnorr_with_scalar(&scalar.0, &pub_key, sighash32)
}

#[allow(dead_code)]
fn evm_sign_raw_hash(handle: i64, hash32: &[u8]) -> Result<[u8; 65], &'static str> {
    let (scalar, _) = read_evm_session_material(handle)?;
    sign_evm_prehash_with_scalar(&scalar.0, hash32)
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
// Kaspa Canonical Reconstruction, Sighash, TxId, ReviewHash & Ticketed Sign
// ============================================================================

#[derive(Clone, Debug)]
struct ParsedKaspaInput {
    prev_tx_id: [u8; 32],
    prev_index: u32,
    sequence: u64,
    sig_op_count: u8,
    compute_budget: u16,
    utxo_amount: u64,
    utxo_spk_version: u16,
    utxo_spk_script: Vec<u8>,
    utxo_covenant_id: Option<[u8; 32]>,
}

#[derive(Clone, Debug)]
struct ParsedKaspaOutput {
    amount: u64,
    spk_version: u16,
    spk_script: Vec<u8>,
    covenant: Option<(u16, [u8; 32])>,
}

#[derive(Clone, Debug)]
struct ParsedKaspaTx {
    version: u16,
    inputs: Vec<ParsedKaspaInput>,
    outputs: Vec<ParsedKaspaOutput>,
    lock_time: u64,
    subnetwork_id: [u8; 20],
    gas: u64,
    payload: Vec<u8>,
}

#[derive(Clone, Debug)]
struct ParsedSignInputReq {
    index: usize,
    sighash_type: u8,
    redeem_script: Option<Vec<u8>>,
    is_dapp_signing: bool,
}

fn parse_json_u64(val: Option<&Value>, default_val: Option<u64>) -> Result<u64, &'static str> {
    match val {
        None | Some(Value::Null) => default_val.ok_or("Missing required numeric field"),
        Some(Value::Number(n)) => {
            if let Some(v) = n.as_u64() {
                Ok(v)
            } else if let Some(v) = n.as_i64() {
                if v < 0 {
                    Err("Negative integer value is not allowed")
                } else {
                    Ok(v as u64)
                }
            } else {
                Err("Invalid floating-point numeric field")
            }
        }
        Some(Value::String(s)) => {
            let trimmed = s.trim();
            if trimmed.is_empty() {
                return default_val.ok_or("Blank numeric field");
            }
            if let Some(hex_body) = trimmed.strip_prefix("0x").or_else(|| trimmed.strip_prefix("0X")) {
                u64::from_str_radix(hex_body, 16).map_err(|_| "Invalid hex uint64 field")
            } else {
                trimmed.parse::<u64>().map_err(|_| "Invalid decimal uint64 field")
            }
        }
        Some(_) => Err("Unsupported JSON type for numeric field"),
    }
}

fn parse_kaspa_spk(val: Option<&Value>) -> Result<(u16, Vec<u8>), &'static str> {
    let spk_val = val.ok_or("Missing scriptPublicKey")?;
    match spk_val {
        Value::String(s) => {
            let clean: String = s.trim().trim_start_matches("0x").trim_start_matches("0X").chars().filter(|c| !c.is_whitespace()).collect();
            if clean.starts_with("0000") && clean.len() > 4 {
                let raw = decode_hex_str(&clean)?;
                if raw.len() < 2 {
                    return Err("Malformed flat scriptPublicKey");
                }
                let ver = u16::from_be_bytes([raw[0], raw[1]]);
                Ok((ver, raw[2..].to_vec()))
            } else {
                Ok((0, decode_hex_str(&clean)?))
            }
        }
        Value::Object(map) => {
            let ver_u64 = parse_json_u64(map.get("version"), Some(0))?;
            let ver = u16::try_from(ver_u64).map_err(|_| "scriptPublicKey version exceeds u16")?;
            let script_str = map
                .get("script")
                .or_else(|| map.get("scriptPublicKey"))
                .and_then(|v| v.as_str())
                .ok_or("Missing scriptPublicKey.script")?;
            Ok((ver, decode_hex_str(script_str)?))
        }
        _ => Err("Invalid scriptPublicKey JSON format"),
    }
}

fn parse_kaspa_tx_and_sign_inputs(
    tx_json: &str,
    sign_inputs_json: &str,
) -> Result<(ParsedKaspaTx, Vec<ParsedSignInputReq>), &'static str> {
    let root: Value = serde_json::from_str(tx_json).map_err(|_| "Malformed Kaspa transaction JSON")?;
    let tx_node = root
        .get("transaction")
        .filter(|v| v.is_object())
        .or_else(|| root.get("tx").filter(|v| v.is_object()))
        .unwrap_or(&root);

    let obj = tx_node.as_object().ok_or("Kaspa transaction must be a JSON object")?;
    let ver_u64 = parse_json_u64(obj.get("version"), Some(0))?;
    if ver_u64 > 1 {
        return Err("Unsupported Kaspa transaction version (only v0 and v1 supported)");
    }
    let version = ver_u64 as u16;

    let inputs_arr = obj
        .get("inputs")
        .and_then(|v| v.as_array())
        .ok_or("Kaspa transaction must contain inputs array")?;
    if inputs_arr.is_empty() {
        return Err("Kaspa transaction must contain at least one input");
    }
    let outputs_arr = obj
        .get("outputs")
        .and_then(|v| v.as_array())
        .ok_or("Kaspa transaction must contain outputs array")?;
    if outputs_arr.is_empty() {
        return Err("Kaspa transaction must contain at least one output");
    }

    let utxos_arr = obj
        .get("utxoEntries")
        .or_else(|| obj.get("utxos"))
        .or_else(|| root.get("utxoEntries"))
        .or_else(|| root.get("utxos"))
        .and_then(|v| v.as_array());

    let mut inputs = Vec::with_capacity(inputs_arr.len());
    let mut seen_outpoints: BTreeSet<([u8; 32], u32)> = BTreeSet::new();

    for (i, inp_val) in inputs_arr.iter().enumerate() {
        let inp_obj = inp_val.as_object().ok_or("Kaspa input must be a JSON object")?;
        let outpoint_val = inp_obj
            .get("previousOutpoint")
            .or_else(|| inp_obj.get("previous_outpoint"))
            .or_else(|| inp_obj.get("outpoint"))
            .or_else(|| inp_obj.get("prevOutpoint"))
            .or_else(|| inp_obj.get("prev_outpoint"));

        let (prev_tx_id, prev_index) = match outpoint_val {
            Some(Value::String(s)) => {
                let trimmed = s.trim();
                let delim = if trimmed.contains(':') { ':' } else if trimmed.contains('/') { '/' } else {
                    return Err("String outpoint must use ':' or '/' delimiter");
                };
                let mut parts = trimmed.splitn(2, delim);
                let txid_str = parts.next().ok_or("Missing outpoint transactionId")?;
                let idx_str = parts.next().ok_or("Missing outpoint index")?;
                let tid = decode_hex_32(txid_str)?;
                let idx = idx_str.trim().parse::<u32>().map_err(|_| "Invalid outpoint index")?;
                (tid, idx)
            }
            Some(Value::Object(op_obj)) => {
                let txid_str = ["transactionId", "transaction_id", "txId", "tx_id", "txid", "hash", "tx_hash", "id"]
                    .iter()
                    .find_map(|k| op_obj.get(*k).and_then(|v| v.as_str()).filter(|s| !s.trim().is_empty()))
                    .ok_or("Missing outpoint transactionId")?;
                let idx_val = ["index", "outputIndex", "output_index", "outpointIndex", "outpoint_index", "vout", "n"]
                    .iter()
                    .find_map(|k| op_obj.get(*k));
                let tid = decode_hex_32(txid_str)?;
                let idx_u64 = parse_json_u64(idx_val, None)?;
                let idx = u32::try_from(idx_u64).map_err(|_| "Outpoint index exceeds u32")?;
                (tid, idx)
            }
            _ => {
                let txid_str = ["transactionId", "transaction_id", "txId", "tx_id", "txid", "hash", "tx_hash"]
                    .iter()
                    .find_map(|k| inp_obj.get(*k).and_then(|v| v.as_str()).filter(|s| !s.trim().is_empty()))
                    .ok_or("Missing input previousOutpoint")?;
                let idx_val = ["index", "outputIndex", "output_index", "outpointIndex", "outpoint_index", "vout", "n"]
                    .iter()
                    .find_map(|k| inp_obj.get(*k));
                let tid = decode_hex_32(txid_str)?;
                let idx_u64 = parse_json_u64(idx_val, Some(0))?;
                let idx = u32::try_from(idx_u64).map_err(|_| "Outpoint index exceeds u32")?;
                (tid, idx)
            }
        };

        if !seen_outpoints.insert((prev_tx_id, prev_index)) {
            return Err("Duplicate input previousOutpoint detected");
        }

        let sequence = parse_json_u64(inp_obj.get("sequence"), Some(0))?;
        let default_sig_ops = if version >= 1 { 0 } else { 1 };
        let sig_op_u64 = parse_json_u64(
            inp_obj.get("sigOpCount").or_else(|| inp_obj.get("sig_op_count")),
            Some(default_sig_ops),
        )?;
        let sig_op_count = u8::try_from(sig_op_u64).map_err(|_| "sigOpCount exceeds u8")?;
        let cb_u64 = parse_json_u64(
            inp_obj.get("computeBudget").or_else(|| inp_obj.get("compute_budget")),
            Some(0),
        )?;
        let compute_budget = u16::try_from(cb_u64).map_err(|_| "computeBudget exceeds u16")?;

        let utxo_val = inp_obj
            .get("utxoEntry")
            .or_else(|| inp_obj.get("utxo_entry"))
            .or_else(|| inp_obj.get("utxo"))
            .or_else(|| inp_obj.get("entry"))
            .or_else(|| utxos_arr.and_then(|arr| arr.get(i)))
            .unwrap_or(inp_val);
        let utxo_obj = utxo_val.as_object().ok_or("Invalid input utxoEntry object")?;

        let utxo_amount = parse_json_u64(
            utxo_obj.get("amount").or_else(|| utxo_obj.get("value")),
            None,
        )?;
        let (utxo_spk_version, utxo_spk_script) = parse_kaspa_spk(
            utxo_obj
                .get("scriptPublicKey")
                .or_else(|| utxo_obj.get("script_public_key")),
        )?;
        let cov_id_opt = utxo_obj
            .get("covenantId")
            .or_else(|| utxo_obj.get("covenant_id"))
            .or_else(|| utxo_obj.get("covenant").and_then(|c| c.get("covenantId").or_else(|| c.get("covenant_id"))))
            .and_then(|v| v.as_str())
            .filter(|s| !s.trim().is_empty())
            .map(decode_hex_32)
            .transpose()?;

        inputs.push(ParsedKaspaInput {
            prev_tx_id,
            prev_index,
            sequence,
            sig_op_count,
            compute_budget,
            utxo_amount,
            utxo_spk_version,
            utxo_spk_script,
            utxo_covenant_id: cov_id_opt,
        });
    }

    let mut outputs = Vec::with_capacity(outputs_arr.len());
    for out_val in outputs_arr {
        let out_obj = out_val.as_object().ok_or("Kaspa output must be a JSON object")?;
        let amount = parse_json_u64(
            out_obj.get("value").or_else(|| out_obj.get("amount")),
            None,
        )?;
        let (spk_version, spk_script) = parse_kaspa_spk(
            out_obj
                .get("scriptPublicKey")
                .or_else(|| out_obj.get("script_public_key")),
        )?;
        let cov_val = out_obj.get("covenant").filter(|v| !v.is_null());
        let covenant = if let Some(cv) = cov_val {
            if version == 0 {
                return Err("Version 0 Kaspa transactions cannot contain output covenants");
            }
            let cov_obj = cv.as_object().ok_or("Output covenant must be a JSON object")?;
            let cov_id_str = cov_obj
                .get("covenantId")
                .or_else(|| cov_obj.get("covenant_id"))
                .and_then(|v| v.as_str())
                .ok_or("Output covenant missing covenantId")?;
            let cov_id = decode_hex_32(cov_id_str)?;
            let auth_u64 = parse_json_u64(
                cov_obj.get("authorizingInput").or_else(|| cov_obj.get("authorizing_input")),
                Some(0),
            )?;
            let auth_input = u16::try_from(auth_u64).map_err(|_| "authorizingInput exceeds u16")?;
            if (auth_input as usize) >= inputs.len() {
                return Err("Output covenant authorizingInput out of bounds");
            }
            Some((auth_input, cov_id))
        } else {
            None
        };
        outputs.push(ParsedKaspaOutput {
            amount,
            spk_version,
            spk_script,
            covenant,
        });
    }

    let lock_time = parse_json_u64(
        obj.get("lockTime").or_else(|| obj.get("lock_time")),
        Some(0),
    )?;
    let gas = parse_json_u64(obj.get("gas"), Some(0))?;
    let sub_str = obj
        .get("subnetworkId")
        .or_else(|| obj.get("subnetwork_id"))
        .and_then(|v| v.as_str())
        .unwrap_or("");
    let subnetwork_id = if sub_str.trim().is_empty() {
        [0u8; 20]
    } else {
        let sub_bytes = decode_hex_str(sub_str)?;
        if sub_bytes.len() != 20 {
            return Err("subnetworkId must be 20 bytes");
        }
        let mut arr = [0u8; 20];
        arr.copy_from_slice(&sub_bytes);
        arr
    };

    let payload_str = obj.get("payload").and_then(|v| v.as_str()).unwrap_or("");
    let payload = if payload_str.trim().is_empty() {
        Vec::new()
    } else {
        decode_hex_str(payload_str)?
    };

    let sign_arr: Vec<Value> = serde_json::from_str(sign_inputs_json)
        .map_err(|_| "Malformed signInputs JSON")?;
    if sign_arr.is_empty() {
        return Err("signInputs cannot be empty");
    }
    let mut sign_reqs = Vec::with_capacity(sign_arr.len());
    let mut seen_sign_idx = BTreeSet::new();
    for item in sign_arr {
        let (idx_u64, sh_u64, redeem_script, is_dapp_signing) = match &item {
            Value::Number(_) | Value::String(_) => {
                (parse_json_u64(Some(&item), None)?, KASPA_SIGHASH_ALL as u64, None, false)
            }
            Value::Object(m) => {
                let idx_val = m.get("index").or_else(|| m.get("inputIndex"));
                let idx = parse_json_u64(idx_val, None)?;
                let sh = parse_json_u64(
                    m.get("sighashType").or_else(|| m.get("sighash_type")),
                    Some(KASPA_SIGHASH_ALL as u64),
                )?;
                let rs_opt = m
                    .get("redeemScript")
                    .or_else(|| m.get("redeem_script"))
                    .and_then(|v| v.as_str())
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .map(decode_hex_str)
                    .transpose()?;
                let dapp_flag = m
                    .get("isDappSigning")
                    .or_else(|| m.get("is_dapp_signing"))
                    .and_then(|v| v.as_bool())
                    .unwrap_or(false);
                (idx, sh, rs_opt, dapp_flag)
            }
            _ => return Err("Invalid signInput entry"),
        };
        let index = usize::try_from(idx_u64).map_err(|_| "signInput index overflow")?;
        if index >= inputs.len() {
            return Err("signInput index out of bounds");
        }
        if !seen_sign_idx.insert(index) {
            return Err("Duplicate signInput index");
        }
        let sh = u8::try_from(sh_u64).map_err(|_| "Invalid sighashType")?;
        let base_sh = sh & KASPA_SIGHASH_MASK;
        if base_sh != KASPA_SIGHASH_ALL && base_sh != KASPA_SIGHASH_NONE && base_sh != KASPA_SIGHASH_SINGLE {
            return Err("Unsupported Kaspa sighashType");
        }
        if (sh & !(KASPA_SIGHASH_MASK | KASPA_SIGHASH_ANYONECANPAY)) != 0 {
            return Err("Unsupported Kaspa sighashType flags");
        }
        sign_reqs.push(ParsedSignInputReq {
            index,
            sighash_type: sh,
            redeem_script,
            is_dapp_signing,
        });
    }

    // Amount conservation validation against overflow and fee tampering
    let mut total_in: u64 = 0;
    for inp in &inputs {
        total_in = total_in
            .checked_add(inp.utxo_amount)
            .ok_or("Kaspa transaction input sum overflow")?;
    }
    let mut total_out: u64 = 0;
    for out in &outputs {
        total_out = total_out
            .checked_add(out.amount)
            .ok_or("Kaspa transaction output sum overflow")?;
    }
    let has_anyone_can_pay = sign_reqs
        .iter()
        .any(|r| (r.sighash_type & KASPA_SIGHASH_ANYONECANPAY) != 0);
    if !has_anyone_can_pay && total_in < total_out {
        return Err("Kaspa transaction output sum exceeds input UTXO sum");
    }

    Ok((
        ParsedKaspaTx {
            version,
            inputs,
            outputs,
            lock_time,
            subnetwork_id,
            gas,
            payload,
        },
        sign_reqs,
    ))
}

fn write_kaspa_sighash_output(buf: &mut Vec<u8>, out: &ParsedKaspaOutput, tx_version: u16) {
    buf.extend_from_slice(&out.amount.to_le_bytes());
    buf.extend_from_slice(&out.spk_version.to_le_bytes());
    buf.extend_from_slice(&(out.spk_script.len() as u64).to_le_bytes());
    buf.extend_from_slice(&out.spk_script);
    if tx_version >= 1 {
        match out.covenant {
            None => buf.push(0u8),
            Some((auth_input, ref cov_id)) => {
                buf.push(1u8);
                buf.extend_from_slice(&auth_input.to_le_bytes());
                buf.extend_from_slice(cov_id);
            }
        }
    }
}

fn calc_kaspa_sighash(
    tx: &ParsedKaspaTx,
    input_index: usize,
    sighash_type: u8,
) -> Result<[u8; 32], &'static str> {
    let input = tx.inputs.get(input_index).ok_or("Input index out of bounds")?;
    let key = b"TransactionSigningHash";

    let previous_outputs_hash = if (sighash_type & KASPA_SIGHASH_ANYONECANPAY) == 0 {
        let mut buf = Vec::with_capacity(tx.inputs.len() * 36);
        for inp in &tx.inputs {
            buf.extend_from_slice(&inp.prev_tx_id);
            buf.extend_from_slice(&inp.prev_index.to_le_bytes());
        }
        blake2b_256(&buf, key)?
    } else {
        [0u8; 32]
    };

    let base_sh = sighash_type & KASPA_SIGHASH_MASK;
    let sequences_hash = if (sighash_type & KASPA_SIGHASH_ANYONECANPAY) == 0
        && base_sh != KASPA_SIGHASH_SINGLE
        && base_sh != KASPA_SIGHASH_NONE
    {
        let mut buf = Vec::with_capacity(tx.inputs.len() * 8);
        for inp in &tx.inputs {
            buf.extend_from_slice(&inp.sequence.to_le_bytes());
        }
        blake2b_256(&buf, key)?
    } else {
        [0u8; 32]
    };

    let sig_op_counts_hash = if tx.version < 1 {
        if (sighash_type & KASPA_SIGHASH_ANYONECANPAY) == 0 {
            let mut buf = Vec::with_capacity(tx.inputs.len());
            for inp in &tx.inputs {
                buf.push(inp.sig_op_count);
            }
            Some(blake2b_256(&buf, key)?)
        } else {
            Some([0u8; 32])
        }
    } else {
        None
    };

    let mut input_data = Vec::with_capacity(64 + input.utxo_spk_script.len());
    input_data.extend_from_slice(&input.prev_tx_id);
    input_data.extend_from_slice(&input.prev_index.to_le_bytes());
    input_data.extend_from_slice(&input.utxo_spk_version.to_le_bytes());
    input_data.extend_from_slice(&(input.utxo_spk_script.len() as u64).to_le_bytes());
    input_data.extend_from_slice(&input.utxo_spk_script);
    input_data.extend_from_slice(&input.utxo_amount.to_le_bytes());
    input_data.extend_from_slice(&input.sequence.to_le_bytes());
    if tx.version < 1 {
        input_data.push(input.sig_op_count);
    }

    let outputs_hash = match base_sh {
        KASPA_SIGHASH_ALL => {
            let mut buf = Vec::new();
            for out in &tx.outputs {
                write_kaspa_sighash_output(&mut buf, out, tx.version);
            }
            blake2b_256(&buf, key)?
        }
        KASPA_SIGHASH_SINGLE => {
            if let Some(out) = tx.outputs.get(input_index) {
                let mut buf = Vec::new();
                write_kaspa_sighash_output(&mut buf, out, tx.version);
                blake2b_256(&buf, key)?
            } else {
                [0u8; 32]
            }
        }
        _ => [0u8; 32],
    };

    let is_native_subnetwork = tx.subnetwork_id.iter().all(|&b| b == 0);
    let payload_hash = if is_native_subnetwork && tx.payload.is_empty() {
        [0u8; 32]
    } else {
        let mut pbuf = Vec::with_capacity(8 + tx.payload.len());
        pbuf.extend_from_slice(&(tx.payload.len() as u64).to_le_bytes());
        pbuf.extend_from_slice(&tx.payload);
        blake2b_256(&pbuf, key)?
    };

    let mut total = Vec::with_capacity(200 + input_data.len());
    total.extend_from_slice(&tx.version.to_le_bytes());
    total.extend_from_slice(&previous_outputs_hash);
    total.extend_from_slice(&sequences_hash);
    if let Some(h) = sig_op_counts_hash {
        total.extend_from_slice(&h);
    }
    total.extend_from_slice(&input_data);
    total.extend_from_slice(&outputs_hash);
    total.extend_from_slice(&tx.lock_time.to_le_bytes());
    total.extend_from_slice(&tx.subnetwork_id);
    total.extend_from_slice(&tx.gas.to_le_bytes());
    total.extend_from_slice(&payload_hash);
    total.push(sighash_type);

    blake2b_256(&total, key)
}

fn calc_kaspa_transaction_id(tx: &ParsedKaspaTx) -> Result<[u8; 32], &'static str> {
    let mut buf = Vec::new();
    buf.extend_from_slice(&tx.version.to_le_bytes());
    buf.extend_from_slice(&(tx.inputs.len() as u64).to_le_bytes());
    for inp in &tx.inputs {
        buf.extend_from_slice(&inp.prev_tx_id);
        buf.extend_from_slice(&inp.prev_index.to_le_bytes());
        buf.extend_from_slice(&0u64.to_le_bytes()); // Empty sig script for TxID
        buf.extend_from_slice(&inp.sequence.to_le_bytes());
    }
    buf.extend_from_slice(&(tx.outputs.len() as u64).to_le_bytes());
    for out in &tx.outputs {
        write_kaspa_sighash_output(&mut buf, out, tx.version);
    }
    buf.extend_from_slice(&tx.lock_time.to_le_bytes());
    buf.extend_from_slice(&tx.subnetwork_id);
    buf.extend_from_slice(&tx.gas.to_le_bytes());
    let is_native_subnetwork = tx.subnetwork_id.iter().all(|&b| b == 0);
    if is_native_subnetwork && tx.payload.is_empty() {
        buf.extend_from_slice(&0u64.to_le_bytes());
    } else {
        buf.extend_from_slice(&(tx.payload.len() as u64).to_le_bytes());
        buf.extend_from_slice(&tx.payload);
    }
    blake2b_256(&buf, b"TransactionID")
}

fn kaspa_tx_review_hash_internal(tx: &ParsedKaspaTx, sign_reqs: &[ParsedSignInputReq]) -> [u8; 32] {
    let mut hasher = <Sha256 as sha2::Digest>::new();
    sha2::Digest::update(&mut hasher, b"KAZIUM_KASPA_TX_REVIEW_V1");
    sha2::Digest::update(&mut hasher, &tx.version.to_le_bytes());
    sha2::Digest::update(&mut hasher, &tx.lock_time.to_le_bytes());
    sha2::Digest::update(&mut hasher, &tx.subnetwork_id);
    sha2::Digest::update(&mut hasher, &tx.gas.to_le_bytes());
    sha2::Digest::update(&mut hasher, &(tx.payload.len() as u64).to_le_bytes());
    sha2::Digest::update(&mut hasher, &tx.payload);

    sha2::Digest::update(&mut hasher, &(tx.inputs.len() as u64).to_le_bytes());
    for inp in &tx.inputs {
        sha2::Digest::update(&mut hasher, &inp.prev_tx_id);
        sha2::Digest::update(&mut hasher, &inp.prev_index.to_le_bytes());
        sha2::Digest::update(&mut hasher, &inp.sequence.to_le_bytes());
        sha2::Digest::update(&mut hasher, &[inp.sig_op_count]);
        sha2::Digest::update(&mut hasher, &inp.compute_budget.to_le_bytes());
        sha2::Digest::update(&mut hasher, &inp.utxo_amount.to_le_bytes());
        sha2::Digest::update(&mut hasher, &inp.utxo_spk_version.to_le_bytes());
        sha2::Digest::update(&mut hasher, &(inp.utxo_spk_script.len() as u64).to_le_bytes());
        sha2::Digest::update(&mut hasher, &inp.utxo_spk_script);
        match inp.utxo_covenant_id {
            None => sha2::Digest::update(&mut hasher, &[0u8]),
            Some(ref cid) => {
                sha2::Digest::update(&mut hasher, &[1u8]);
                sha2::Digest::update(&mut hasher, cid);
            }
        }
    }

    sha2::Digest::update(&mut hasher, &(tx.outputs.len() as u64).to_le_bytes());
    for out in &tx.outputs {
        sha2::Digest::update(&mut hasher, &out.amount.to_le_bytes());
        sha2::Digest::update(&mut hasher, &out.spk_version.to_le_bytes());
        sha2::Digest::update(&mut hasher, &(out.spk_script.len() as u64).to_le_bytes());
        sha2::Digest::update(&mut hasher, &out.spk_script);
        match out.covenant {
            None => sha2::Digest::update(&mut hasher, &[0u8]),
            Some((auth, ref cid)) => {
                sha2::Digest::update(&mut hasher, &[1u8]);
                sha2::Digest::update(&mut hasher, &auth.to_le_bytes());
                sha2::Digest::update(&mut hasher, cid);
            }
        }
    }

    let mut canonical_reqs = sign_reqs.to_vec();
    canonical_reqs.sort_by_key(|r| r.index);
    sha2::Digest::update(&mut hasher, &(canonical_reqs.len() as u64).to_le_bytes());
    for req in &canonical_reqs {
        sha2::Digest::update(&mut hasher, &(req.index as u32).to_le_bytes());
        sha2::Digest::update(&mut hasher, &[req.sighash_type]);
        if let Some(ref rs) = req.redeem_script {
            sha2::Digest::update(&mut hasher, &[1u8]);
            sha2::Digest::update(&mut hasher, &(rs.len() as u64).to_le_bytes());
            sha2::Digest::update(&mut hasher, rs);
        }
    }

    let digest = sha2::Digest::finalize(hasher);
    let mut out = [0u8; 32];
    out.copy_from_slice(&digest);
    out
}

pub fn compute_kaspa_tx_review_hash(
    tx_json: &str,
    sign_inputs_json: &str,
) -> Result<[u8; 32], &'static str> {
    let (tx, reqs) = parse_kaspa_tx_and_sign_inputs(tx_json, sign_inputs_json)?;
    Ok(kaspa_tx_review_hash_internal(&tx, &reqs))
}

pub fn compute_kaspa_personal_message_review_hash(message: &[u8]) -> Result<[u8; 32], &'static str> {
    if message.len() > 1_048_576 {
        return Err("Personal message exceeds maximum length");
    }
    let len_le = (message.len() as u64).to_le_bytes();
    Ok(sha256_hash_slice(&[
        b"KAZIUM_KASPA_PERSONAL_MSG_REVIEW_V1",
        &len_le,
        message,
    ]))
}

fn push_kaspa_script_data(buf: &mut Vec<u8>, data: &[u8]) -> Result<(), &'static str> {
    let len = data.len();
    if len == 0 {
        buf.push(0x00);
    } else if len <= 75 {
        buf.push(len as u8);
    } else if len <= 255 {
        buf.push(0x4c);
        buf.push(len as u8);
    } else if len <= 65535 {
        buf.push(0x4d);
        buf.extend_from_slice(&(len as u16).to_le_bytes());
    } else {
        return Err("Kaspa script push data exceeds maximum size");
    }
    buf.extend_from_slice(data);
    Ok(())
}

fn build_kaspa_signature_script(
    sig_bytes: &[u8],
    sighash_type: u8,
    redeem_script: Option<&[u8]>,
) -> Result<Vec<u8>, &'static str> {
    if sig_bytes.len() != 64 {
        return Err("Schnorr signature must be 64 bytes");
    }
    let mut sig_and_type = [0u8; 65];
    sig_and_type[..64].copy_from_slice(sig_bytes);
    sig_and_type[64] = sighash_type;
    let mut script = Vec::with_capacity(66 + redeem_script.map(|r| r.len() + 4).unwrap_or(0));
    push_kaspa_script_data(&mut script, &sig_and_type)?;
    if let Some(rs) = redeem_script {
        push_kaspa_script_data(&mut script, rs)?;
    }
    Ok(script)
}

fn serialize_signed_kaspa_tx(
    tx: &ParsedKaspaTx,
    sig_scripts: &[Vec<u8>],
) -> Vec<u8> {
    let mut buf = Vec::with_capacity(256);
    buf.extend_from_slice(&tx.version.to_le_bytes());
    buf.extend_from_slice(&(tx.inputs.len() as u64).to_le_bytes());
    for (idx, inp) in tx.inputs.iter().enumerate() {
        buf.extend_from_slice(&inp.prev_tx_id);
        buf.extend_from_slice(&inp.prev_index.to_le_bytes());
        let ss = sig_scripts.get(idx).map(|v| v.as_slice()).unwrap_or(&[]);
        buf.extend_from_slice(&(ss.len() as u64).to_le_bytes());
        buf.extend_from_slice(ss);
        buf.extend_from_slice(&inp.sequence.to_le_bytes());
    }
    buf.extend_from_slice(&(tx.outputs.len() as u64).to_le_bytes());
    for out in &tx.outputs {
        write_kaspa_sighash_output(&mut buf, out, tx.version);
    }
    buf.extend_from_slice(&tx.lock_time.to_le_bytes());
    buf.extend_from_slice(&tx.subnetwork_id);
    buf.extend_from_slice(&tx.gas.to_le_bytes());
    let is_native_subnetwork = tx.subnetwork_id.iter().all(|&b| b == 0);
    if is_native_subnetwork && tx.payload.is_empty() {
        buf.extend_from_slice(&0u64.to_le_bytes());
    } else {
        buf.extend_from_slice(&(tx.payload.len() as u64).to_le_bytes());
        buf.extend_from_slice(&tx.payload);
    }
    buf
}

fn estimate_kaspa_compute_mass(tx: &ParsedKaspaTx, sig_scripts: &[Vec<u8>], serialized_len: usize) -> u64 {
    let total_sig_ops: u64 = tx.inputs.iter().map(|i| i.sig_op_count as u64).sum();
    let total_compute_budget: u64 = tx.inputs.iter().map(|i| i.compute_budget as u64).sum();
    let spk_bytes: u64 = tx.outputs.iter().map(|o| (o.spk_script.len() + 2) as u64).sum();
    let sig_bytes: u64 = sig_scripts.iter().map(|s| s.len() as u64).sum();
    let base = (serialized_len as u64)
        .saturating_add(spk_bytes.saturating_mul(10))
        .saturating_add(sig_bytes)
        .saturating_add(total_sig_ops.saturating_mul(1000))
        .saturating_add(total_compute_budget);
    base
}

pub fn kaspa_sign_transaction_authorized(
    handle: i64,
    ticket: &str,
    network_id: &str,
    tx_json: &str,
    sign_inputs_json: &str,
) -> Result<String, &'static str> {
    let (scalar, pub_key, pub_key_hex) = read_kaspa_session_material(handle)?;
    let (tx, reqs) = parse_kaspa_tx_and_sign_inputs(tx_json, sign_inputs_json)?;
    let review_hash = kaspa_tx_review_hash_internal(&tx, &reqs);
    consume_authorization_ticket(
        ticket,
        OP_KASPA_TX,
        &pub_key_hex,
        network_id,
        &review_hash,
    )?;

    for req in &reqs {
        let inp = &tx.inputs[req.index];
        if !req.is_dapp_signing && inp.utxo_spk_script.len() == 34
            && inp.utxo_spk_script[0] == 0x20
            && inp.utxo_spk_script[33] == 0xac
            && inp.utxo_spk_script[1..33] != pub_key
        {
            return Err("Input P2PK script does not belong to active wallet public key");
        }
        if inp.utxo_spk_script.len() == 35
            && inp.utxo_spk_script[0] == 0xaa
            && inp.utxo_spk_script[1] == 0x20
            && inp.utxo_spk_script[34] == 0x87
        {
            if let Some(ref rs) = req.redeem_script {
                let rs_hash = blake2b_256(rs, b"")?;
                if rs_hash != inp.utxo_spk_script[2..34] {
                    return Err("Redeem script does not match P2SH scriptPublicKey");
                }
            }
        }
    }

    let tx_id = calc_kaspa_transaction_id(&tx)?;
    let mut sig_entries = Vec::with_capacity(reqs.len());
    let mut input_sig_scripts = vec![Vec::new(); tx.inputs.len()];
    for req in &reqs {
        let sighash = Zeroizing::new(calc_kaspa_sighash(&tx, req.index, req.sighash_type)?);
        let sig_hex = sign_kaspa_schnorr_with_scalar(&scalar.0, &pub_key, sighash.as_ref())?;
        let sig_raw = decode_hex_str(&sig_hex)?;
        let sig_script = build_kaspa_signature_script(
            &sig_raw,
            req.sighash_type,
            req.redeem_script.as_deref(),
        )?;
        let sig_script_hex = bytes_to_hex_lower(&sig_script);
        input_sig_scripts[req.index] = sig_script;
        sig_entries.push(serde_json::json!({
            "index": req.index,
            "sighashType": req.sighash_type,
            "signatureHex": sig_hex,
            "signatureScript": sig_script_hex,
        }));
    }

    let serialized = serialize_signed_kaspa_tx(&tx, &input_sig_scripts);
    let tx_hash = blake2b_256(&serialized, b"TransactionHash")?;
    let calculated_mass = estimate_kaspa_compute_mass(&tx, &input_sig_scripts, serialized.len());

    let response = serde_json::json!({
        "txId": bytes_to_hex_lower(&tx_id),
        "txHash": bytes_to_hex_lower(&tx_hash),
        "reviewHash": bytes_to_hex_lower(&review_hash),
        "serializedBytes": bytes_to_hex_lower(&serialized),
        "calculatedMass": calculated_mass,
        "signatures": sig_entries,
    });
    Ok(response.to_string())
}

pub fn kaspa_sign_personal_message_authorized(
    handle: i64,
    ticket: &str,
    network_id: &str,
    message: &[u8],
) -> Result<String, &'static str> {
    let (scalar, pub_key, pub_key_hex) = read_kaspa_session_material(handle)?;
    let review_hash = compute_kaspa_personal_message_review_hash(message)?;
    consume_authorization_ticket(
        ticket,
        OP_KASPA_PERSONAL_MSG,
        &pub_key_hex,
        network_id,
        &review_hash,
    )?;
    let msg_hash = Zeroizing::new(blake2b_256(message, b"PersonalMessageSigningHash")?);
    sign_kaspa_schnorr_with_scalar(&scalar.0, &pub_key, msg_hash.as_ref())
}

// ============================================================================
// EVM RLP, Reconstruction, EIP-712, ReviewHashes & Ticketed Sign
// ============================================================================

fn trim_leading_zeros(bytes: &[u8]) -> &[u8] {
    match bytes.iter().position(|&b| b != 0) {
        Some(pos) => &bytes[pos..],
        None => &[],
    }
}

fn encode_u64_minimal_be(val: u64) -> Vec<u8> {
    if val == 0 {
        Vec::new()
    } else {
        trim_leading_zeros(&val.to_be_bytes()).to_vec()
    }
}

fn rlp_encode_bytes(data: &[u8]) -> Vec<u8> {
    if data.len() == 1 && data[0] < 0x80 {
        vec![data[0]]
    } else if data.len() <= 55 {
        let mut out = Vec::with_capacity(1 + data.len());
        out.push(0x80 + (data.len() as u8));
        out.extend_from_slice(data);
        out
    } else {
        let len_bytes = encode_u64_minimal_be(data.len() as u64);
        let mut out = Vec::with_capacity(1 + len_bytes.len() + data.len());
        out.push(0xb7 + (len_bytes.len() as u8));
        out.extend_from_slice(&len_bytes);
        out.extend_from_slice(data);
        out
    }
}

fn rlp_encode_list_payload(payload: &[u8]) -> Vec<u8> {
    if payload.len() <= 55 {
        let mut out = Vec::with_capacity(1 + payload.len());
        out.push(0xc0 + (payload.len() as u8));
        out.extend_from_slice(payload);
        out
    } else {
        let len_bytes = encode_u64_minimal_be(payload.len() as u64);
        let mut out = Vec::with_capacity(1 + len_bytes.len() + payload.len());
        out.push(0xf7 + (len_bytes.len() as u8));
        out.extend_from_slice(&len_bytes);
        out.extend_from_slice(payload);
        out
    }
}

fn rlp_encode_list(items: &[Vec<u8>]) -> Vec<u8> {
    let total_len: usize = items.iter().map(|it| it.len()).sum();
    let mut payload = Vec::with_capacity(total_len);
    for it in items {
        payload.extend_from_slice(it);
    }
    rlp_encode_list_payload(&payload)
}

/// Parses an arbitrary non-negative integer (decimal or 0x hex) into fixed 32-byte big-endian UInt256.
fn parse_u256_be(raw: &str) -> Result<[u8; 32], &'static str> {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.starts_with('-') {
        return Err("Invalid unsigned integer quantity");
    }
    if let Some(hex_part) = trimmed.strip_prefix("0x").or_else(|| trimmed.strip_prefix("0X")) {
        if hex_part.is_empty() || !hex_part.bytes().all(|b| b.is_ascii_hexdigit()) {
            return Err("Invalid hexadecimal integer quantity");
        }
        let padded = if hex_part.len() % 2 == 1 {
            format!("0{}", hex_part)
        } else {
            hex_part.to_string()
        };
        let bytes = decode_hex_str(&padded)?;
        let minimal = trim_leading_zeros(&bytes);
        if minimal.len() > 32 {
            return Err("Unsigned integer overflows 256 bits");
        }
        let mut out = [0u8; 32];
        let start = 32 - minimal.len();
        out[start..].copy_from_slice(minimal);
        return Ok(out);
    }

    if !trimmed.bytes().all(|b| b.is_ascii_digit()) {
        return Err("Invalid decimal integer quantity");
    }
    let mut acc = [0u8; 32];
    for &ch in trimmed.as_bytes() {
        let digit = (ch - b'0') as u16;
        let mut carry = digit;
        for i in (0..32).rev() {
            let val = (acc[i] as u16) * 10 + carry;
            acc[i] = (val & 0xff) as u8;
            carry = val >> 8;
        }
        if carry != 0 {
            return Err("Unsigned integer overflows 256 bits");
        }
    }
    Ok(acc)
}

fn parse_u256_value(val: &Value) -> Result<[u8; 32], &'static str> {
    match val {
        Value::Number(n) => {
            if let Some(v) = n.as_u64() {
                let mut out = [0u8; 32];
                out[24..32].copy_from_slice(&v.to_be_bytes());
                Ok(out)
            } else {
                parse_u256_be(&n.to_string())
            }
        }
        Value::String(s) => parse_u256_be(s),
        _ => Err("Invalid EVM integer field type"),
    }
}

fn parse_i256_twos_complement(val: &Value, bit_width: usize) -> Result<[u8; 32], &'static str> {
    let raw_str = match val {
        Value::Number(n) => n.to_string(),
        Value::String(s) => s.trim().to_string(),
        _ => return Err("Invalid signed integer field type"),
    };
    let trimmed = raw_str.trim();
    if trimmed.is_empty() {
        return Err("Blank signed integer");
    }
    let (is_neg, mag_str) = if let Some(rest) = trimmed.strip_prefix('-') {
        (true, rest.trim())
    } else {
        (false, trimmed)
    };
    let mut mag = parse_u256_be(mag_str)?;
    let is_zero = mag.iter().all(|&b| b == 0);
    if !is_neg || is_zero {
        // Check range <= 2^(bit_width - 1) - 1
        let max_bit_pos = bit_width - 1;
        for byte_idx in 0..32 {
            let bit_high = (31 - byte_idx) * 8 + 7;
            for b in 0..8 {
                let bit_pos = bit_high - b;
                let set = ((mag[byte_idx] >> (7 - b)) & 1) != 0;
                if set && bit_pos >= max_bit_pos {
                    return Err("Signed integer overflows target bit width");
                }
            }
        }
        return Ok(mag);
    }

    // Check magnitude <= 2^(bit_width - 1)
    let min_bit = bit_width - 1;
    let min_byte_idx = 31 - (min_bit / 8);
    let min_bit_mask = 1u8 << (min_bit % 8);
    let mut max_neg_mag = [0u8; 32];
    max_neg_mag[min_byte_idx] = min_bit_mask;
    if mag > max_neg_mag {
        return Err("Signed integer underflows target bit width");
    }

    // Two's complement negation on 256-bit word
    for b in mag.iter_mut() {
        *b = !*b;
    }
    let mut carry = 1u16;
    for b in mag.iter_mut().rev() {
        let s = (*b as u16) + carry;
        *b = (s & 0xff) as u8;
        carry = s >> 8;
    }
    Ok(mag)
}

#[derive(Clone, Debug)]
struct ParsedEvmTx {
    tx_type: u8,
    chain_id: u64,
    from: Option<[u8; 20]>,
    nonce: Vec<u8>,
    gas_price: Vec<u8>,
    max_priority: Vec<u8>,
    max_fee: Vec<u8>,
    gas_limit: Vec<u8>,
    to: [u8; 20],
    value: Vec<u8>,
    data: Vec<u8>,
}

fn field_is_present(obj: &serde_json::Map<String, Value>, key: &str) -> bool {
    match obj.get(key) {
        None | Some(Value::Null) => false,
        Some(Value::String(s)) => !s.trim().is_empty(),
        Some(_) => true,
    }
}

fn parse_evm_quantity_minimal(obj: &serde_json::Map<String, Value>, key: &str) -> Result<Vec<u8>, &'static str> {
    let val = obj
        .get(key)
        .filter(|v| !v.is_null())
        .ok_or("Missing required EVM transaction numeric field")?;
    let u256 = parse_u256_value(val)?;
    Ok(trim_leading_zeros(&u256).to_vec())
}

fn parse_evm_tx(chain_id: u64, tx_json: &str, expected_from: Option<&str>) -> Result<ParsedEvmTx, &'static str> {
    if chain_id == 0 {
        return Err("EVM chainId must be positive");
    }
    let root: Value = serde_json::from_str(tx_json).map_err(|_| "Malformed EVM transaction JSON")?;
    let obj = root.as_object().ok_or("EVM transaction must be a JSON object")?;

    let from_opt = if field_is_present(obj, "from") {
        let f_str = obj.get("from").and_then(|v| v.as_str()).ok_or("Invalid from address")?;
        let f_addr = decode_hex_20(f_str)?;
        if let Some(exp) = expected_from {
            let exp_addr = decode_hex_20(exp)?;
            if f_addr != exp_addr {
                return Err("Transaction sender does not match the active EVM account");
            }
        }
        Some(f_addr)
    } else {
        None
    };

    if field_is_present(obj, "chainId") {
        let req_chain_bytes = parse_evm_quantity_minimal(obj, "chainId")?;
        if req_chain_bytes.len() > 8 {
            return Err("Transaction chain ID overflows u64");
        }
        let mut arr = [0u8; 8];
        arr[8 - req_chain_bytes.len()..].copy_from_slice(&req_chain_bytes);
        let req_id = u64::from_be_bytes(arr);
        if req_id != chain_id {
            return Err("Transaction chain ID does not match the selected network");
        }
    }

    let to_str = obj.get("to").and_then(|v| v.as_str()).ok_or("Missing EVM destination address")?;
    let to = decode_hex_20(to_str)?;

    let nonce = parse_evm_quantity_minimal(obj, "nonce")?;
    let gas_key = if field_is_present(obj, "gas") { "gas" } else { "gasLimit" };
    let gas_limit = parse_evm_quantity_minimal(obj, gas_key)?;
    if gas_limit.is_empty() {
        return Err("Transaction gas limit must be positive");
    }

    let value = if field_is_present(obj, "value") {
        parse_evm_quantity_minimal(obj, "value")?
    } else {
        Vec::new()
    };

    let data_str = obj
        .get("data")
        .filter(|v| !v.is_null())
        .or_else(|| obj.get("input").filter(|v| !v.is_null()))
        .and_then(|v| v.as_str())
        .unwrap_or("0x")
        .trim();
    let data = if data_str.is_empty() || data_str.eq_ignore_ascii_case("0x") {
        Vec::new()
    } else {
        if !(data_str.starts_with("0x") || data_str.starts_with("0X")) {
            return Err("EVM transaction data must be 0x-prefixed hex");
        }
        decode_hex_str(data_str)?
    };

    let has_1559 = field_is_present(obj, "maxFeePerGas") || field_is_present(obj, "maxPriorityFeePerGas");
    let explicit_type = if field_is_present(obj, "type") {
        let tb = parse_evm_quantity_minimal(obj, "type")?;
        let t_val = match tb.len() {
            0 => 0u8,
            1 => tb[0],
            _ => return Err("Unsupported EVM transaction type"),
        };
        Some(t_val)
    } else {
        None
    };

    if has_1559 {
        if let Some(t) = explicit_type {
            if t != 2 {
                return Err("Only legacy type-0 and EIP-1559 type-2 transactions are supported");
            }
        }
        if !field_is_present(obj, "maxFeePerGas") || !field_is_present(obj, "maxPriorityFeePerGas") {
            return Err("Both EIP-1559 fee fields are required");
        }
        let max_fee = parse_evm_quantity_minimal(obj, "maxFeePerGas")?;
        let max_priority = parse_evm_quantity_minimal(obj, "maxPriorityFeePerGas")?;
        let mut mf32 = [0u8; 32];
        let mut mp32 = [0u8; 32];
        mf32[32 - max_fee.len()..].copy_from_slice(&max_fee);
        mp32[32 - max_priority.len()..].copy_from_slice(&max_priority);
        if mf32 < mp32 {
            return Err("Invalid EIP-1559 fee values: maxFeePerGas < maxPriorityFeePerGas");
        }
        Ok(ParsedEvmTx {
            tx_type: 2,
            chain_id,
            from: from_opt,
            nonce,
            gas_price: Vec::new(),
            max_priority,
            max_fee,
            gas_limit,
            to,
            value,
            data,
        })
    } else {
        if let Some(t) = explicit_type {
            if t != 0 {
                return Err("Only legacy type-0 and EIP-1559 type-2 transactions are supported");
            }
        }
        if !field_is_present(obj, "gasPrice") {
            return Err("Transaction must include gasPrice or EIP-1559 fee fields");
        }
        let gas_price = parse_evm_quantity_minimal(obj, "gasPrice")?;
        Ok(ParsedEvmTx {
            tx_type: 0,
            chain_id,
            from: from_opt,
            nonce,
            gas_price,
            max_priority: Vec::new(),
            max_fee: Vec::new(),
            gas_limit,
            to,
            value,
            data,
        })
    }
}

fn evm_tx_review_hash_internal(tx: &ParsedEvmTx) -> [u8; 32] {
    let mut hasher = <Sha256 as sha2::Digest>::new();
    sha2::Digest::update(&mut hasher, b"KAZIUM_EVM_TX_REVIEW_V1");
    sha2::Digest::update(&mut hasher, &[tx.tx_type]);
    sha2::Digest::update(&mut hasher, &tx.chain_id.to_le_bytes());
    match tx.from {
        None => sha2::Digest::update(&mut hasher, &[0u8]),
        Some(ref addr) => {
            sha2::Digest::update(&mut hasher, &[1u8]);
            sha2::Digest::update(&mut hasher, addr);
        }
    }
    let write_len_slice = |h: &mut Sha256, s: &[u8]| {
        sha2::Digest::update(h, &(s.len() as u64).to_le_bytes());
        sha2::Digest::update(h, s);
    };
    write_len_slice(&mut hasher, &tx.nonce);
    write_len_slice(&mut hasher, &tx.gas_price);
    write_len_slice(&mut hasher, &tx.max_priority);
    write_len_slice(&mut hasher, &tx.max_fee);
    write_len_slice(&mut hasher, &tx.gas_limit);
    sha2::Digest::update(&mut hasher, &tx.to);
    write_len_slice(&mut hasher, &tx.value);
    write_len_slice(&mut hasher, &tx.data);

    let digest = sha2::Digest::finalize(hasher);
    let mut out = [0u8; 32];
    out.copy_from_slice(&digest);
    out
}

pub fn compute_evm_tx_review_hash(
    chain_id: u64,
    tx_json: &str,
    expected_from: Option<&str>,
) -> Result<[u8; 32], &'static str> {
    let parsed = parse_evm_tx(chain_id, tx_json, expected_from)?;
    Ok(evm_tx_review_hash_internal(&parsed))
}

pub fn compute_evm_personal_message_review_hash(message: &[u8]) -> Result<[u8; 32], &'static str> {
    if message.len() > 1_048_576 {
        return Err("Prefixed message exceeds maximum length");
    }
    let len_le = (message.len() as u64).to_le_bytes();
    Ok(sha256_hash_slice(&[
        b"KAZIUM_EVM_PERSONAL_MSG_REVIEW_V1",
        &len_le,
        message,
    ]))
}

pub fn compute_evm_eth_message_review_hash(message: &[u8]) -> Result<[u8; 32], &'static str> {
    if message.is_empty() || message.len() > 1_048_576 {
        return Err("eth_sign message is empty or exceeds maximum length");
    }
    let len_le = (message.len() as u64).to_le_bytes();
    Ok(sha256_hash_slice(&[
        b"KAZIUM_EVM_ETH_MSG_REVIEW_V1",
        &len_le,
        message,
    ]))
}

fn sign_and_encode_evm_tx(tx: &ParsedEvmTx, scalar: &[u8; 32]) -> Result<Vec<u8>, &'static str> {
    let preimage = if tx.tx_type == 2 {
        let mut encoded = vec![0x02u8];
        let payload = rlp_encode_list(&[
            rlp_encode_bytes(&encode_u64_minimal_be(tx.chain_id)),
            rlp_encode_bytes(&tx.nonce),
            rlp_encode_bytes(&tx.max_priority),
            rlp_encode_bytes(&tx.max_fee),
            rlp_encode_bytes(&tx.gas_limit),
            rlp_encode_bytes(&tx.to),
            rlp_encode_bytes(&tx.value),
            rlp_encode_bytes(&tx.data),
            rlp_encode_list(&[]),
        ]);
        encoded.extend_from_slice(&payload);
        encoded
    } else {
        rlp_encode_list(&[
            rlp_encode_bytes(&tx.nonce),
            rlp_encode_bytes(&tx.gas_price),
            rlp_encode_bytes(&tx.gas_limit),
            rlp_encode_bytes(&tx.to),
            rlp_encode_bytes(&tx.value),
            rlp_encode_bytes(&tx.data),
            rlp_encode_bytes(&encode_u64_minimal_be(tx.chain_id)),
            rlp_encode_bytes(&[]),
            rlp_encode_bytes(&[]),
        ])
    };

    let mut hasher = <Keccak256 as sha3::Digest>::new();
    sha3::Digest::update(&mut hasher, &preimage);
    let mut tx_hash = Zeroizing::new([0u8; 32]);
    tx_hash.copy_from_slice(&sha3::Digest::finalize(hasher));

    let raw_sig = Zeroizing::new(sign_evm_prehash_with_scalar(scalar, tx_hash.as_ref())?);
    let rec_id = (raw_sig[64].saturating_sub(27)) as u64;
    let r_trimmed = trim_leading_zeros(&raw_sig[..32]);
    let s_trimmed = trim_leading_zeros(&raw_sig[32..64]);

    if tx.tx_type == 2 {
        let y_parity = encode_u64_minimal_be(rec_id);
        let mut out = vec![0x02u8];
        let payload = rlp_encode_list(&[
            rlp_encode_bytes(&encode_u64_minimal_be(tx.chain_id)),
            rlp_encode_bytes(&tx.nonce),
            rlp_encode_bytes(&tx.max_priority),
            rlp_encode_bytes(&tx.max_fee),
            rlp_encode_bytes(&tx.gas_limit),
            rlp_encode_bytes(&tx.to),
            rlp_encode_bytes(&tx.value),
            rlp_encode_bytes(&tx.data),
            rlp_encode_list(&[]),
            rlp_encode_bytes(&y_parity),
            rlp_encode_bytes(r_trimmed),
            rlp_encode_bytes(s_trimmed),
        ]);
        out.extend_from_slice(&payload);
        Ok(out)
    } else {
        let v_eip155 = tx
            .chain_id
            .checked_mul(2)
            .and_then(|x| x.checked_add(35 + rec_id))
            .ok_or("EIP-155 v value overflow")?;
        Ok(rlp_encode_list(&[
            rlp_encode_bytes(&tx.nonce),
            rlp_encode_bytes(&tx.gas_price),
            rlp_encode_bytes(&tx.gas_limit),
            rlp_encode_bytes(&tx.to),
            rlp_encode_bytes(&tx.value),
            rlp_encode_bytes(&tx.data),
            rlp_encode_bytes(&encode_u64_minimal_be(v_eip155)),
            rlp_encode_bytes(r_trimmed),
            rlp_encode_bytes(s_trimmed),
        ]))
    }
}

pub fn evm_sign_transaction_authorized(
    handle: i64,
    ticket: &str,
    network_id: &str,
    chain_id: u64,
    tx_json: &str,
) -> Result<Vec<u8>, &'static str> {
    let (scalar, address) = read_evm_session_material(handle)?;
    let parsed = parse_evm_tx(chain_id, tx_json, Some(&address))?;
    let review_hash = evm_tx_review_hash_internal(&parsed);
    consume_authorization_ticket(
        ticket,
        OP_EVM_TX,
        &address,
        network_id,
        &review_hash,
    )?;
    sign_and_encode_evm_tx(&parsed, &scalar.0)
}

pub fn evm_sign_prefixed_message_authorized(
    handle: i64,
    ticket: &str,
    network_id: &str,
    message: &[u8],
) -> Result<[u8; 65], &'static str> {
    let (scalar, address) = read_evm_session_material(handle)?;
    let review_hash = compute_evm_personal_message_review_hash(message)?;
    consume_authorization_ticket(
        ticket,
        OP_EVM_PERSONAL_MSG,
        &address,
        network_id,
        &review_hash,
    )?;
    let mut hasher = <Keccak256 as sha3::Digest>::new();
    let header = format!("\x19Ethereum Signed Message:\n{}", message.len());
    sha3::Digest::update(&mut hasher, header.as_bytes());
    sha3::Digest::update(&mut hasher, message);
    let mut digest = Zeroizing::new([0u8; 32]);
    digest.copy_from_slice(&sha3::Digest::finalize(hasher));
    sign_evm_prehash_with_scalar(&scalar.0, digest.as_ref())
}

pub fn evm_sign_eth_message_authorized(
    handle: i64,
    ticket: &str,
    network_id: &str,
    message: &[u8],
) -> Result<[u8; 65], &'static str> {
    let (scalar, address) = read_evm_session_material(handle)?;
    let review_hash = compute_evm_eth_message_review_hash(message)?;
    consume_authorization_ticket(
        ticket,
        OP_EVM_ETH_MSG,
        &address,
        network_id,
        &review_hash,
    )?;
    let mut hasher = <Keccak256 as sha3::Digest>::new();
    sha3::Digest::update(&mut hasher, message);
    let mut digest = Zeroizing::new([0u8; 32]);
    digest.copy_from_slice(&sha3::Digest::finalize(hasher));
    sign_evm_prehash_with_scalar(&scalar.0, digest.as_ref())
}

// ============================================================================
// Full EIP-712 Structured Data Encoder & Canonical Digest in Rust
// ============================================================================

#[derive(Deserialize, Clone, Debug)]
struct Eip712Field {
    name: String,
    #[serde(rename = "type")]
    field_type: String,
}

#[derive(Deserialize, Clone, Debug)]
struct Eip712Payload {
    types: BTreeMap<String, Vec<Eip712Field>>,
    #[serde(rename = "primaryType")]
    primary_type: String,
    domain: Value,
    message: Value,
}

fn keccak256_bytes(data: &[u8]) -> [u8; 32] {
    let mut hasher = <Keccak256 as sha3::Digest>::new();
    sha3::Digest::update(&mut hasher, data);
    let digest = sha3::Digest::finalize(hasher);
    let mut out = [0u8; 32];
    out.copy_from_slice(&digest);
    out
}

fn eip712_base_type(raw_type: &str) -> &str {
    match raw_type.find('[') {
        Some(idx) => &raw_type[..idx],
        None => raw_type,
    }
}

fn eip712_collect_deps<'a>(
    types: &'a BTreeMap<String, Vec<Eip712Field>>,
    type_name: &str,
    deps: &mut BTreeSet<String>,
    visiting: &mut BTreeSet<String>,
) -> Result<(), &'static str> {
    if !visiting.insert(type_name.to_string()) {
        return Err("Cyclic struct dependency in EIP-712 types");
    }
    if let Some(fields) = types.get(type_name) {
        for field in fields {
            let base = eip712_base_type(&field.field_type);
            if types.contains_key(base) && !deps.contains(base) {
                deps.insert(base.to_string());
                eip712_collect_deps(types, base, deps, visiting)?;
            }
        }
    }
    visiting.remove(type_name);
    Ok(())
}

fn eip712_encode_type(
    types: &BTreeMap<String, Vec<Eip712Field>>,
    primary_type: &str,
) -> Result<String, &'static str> {
    if !types.contains_key(primary_type) {
        return Err("Unknown EIP-712 struct type");
    }
    let mut deps = BTreeSet::new();
    let mut visiting = BTreeSet::new();
    eip712_collect_deps(types, primary_type, &mut deps, &mut visiting)?;
    deps.remove(primary_type);

    let mut ordered = Vec::with_capacity(1 + deps.len());
    ordered.push(primary_type.to_string());
    ordered.extend(deps);

    let mut out = String::new();
    for t_name in ordered {
        let fields = types.get(&t_name).ok_or("Missing referenced EIP-712 type")?;
        out.push_str(&t_name);
        out.push('(');
        for (idx, field) in fields.iter().enumerate() {
            if idx > 0 {
                out.push(',');
            }
            out.push_str(&field.field_type);
            out.push(' ');
            out.push_str(&field.name);
        }
        out.push(')');
    }
    Ok(out)
}

fn eip712_split_array_type(field_type: &str) -> Result<Option<(&str, Option<usize>)>, &'static str> {
    if !field_type.ends_with(']') {
        return Ok(None);
    }
    let open = field_type.rfind('[').ok_or("Malformed array type in EIP-712")?;
    let inner = &field_type[..open];
    let len_str = &field_type[open + 1..field_type.len() - 1];
    if len_str.is_empty() {
        Ok(Some((inner, None)))
    } else {
        let fixed_len = len_str.parse::<usize>().map_err(|_| "Invalid fixed array length in EIP-712")?;
        Ok(Some((inner, Some(fixed_len))))
    }
}

fn eip712_encode_value(
    types: &BTreeMap<String, Vec<Eip712Field>>,
    field_type: &str,
    val: &Value,
    depth: usize,
) -> Result<[u8; 32], &'static str> {
    if depth > 32 {
        return Err("EIP-712 nesting depth exceeded");
    }
    if let Some((inner_type, expected_len)) = eip712_split_array_type(field_type)? {
        let arr = val.as_array().ok_or("Expected JSON array for EIP-712 array field")?;
        if let Some(exp) = expected_len {
            if arr.len() != exp {
                return Err("EIP-712 fixed array length mismatch");
            }
        }
        let mut concat = Vec::with_capacity(arr.len() * 32);
        for elem in arr {
            let encoded = eip712_encode_value(types, inner_type, elem, depth + 1)?;
            concat.extend_from_slice(&encoded);
        }
        return Ok(keccak256_bytes(&concat));
    }

    if types.contains_key(field_type) {
        if val.is_null() {
            return Ok([0u8; 32]);
        }
        return eip712_hash_struct(types, field_type, val, depth + 1);
    }

    match field_type {
        "address" => {
            let s = val.as_str().ok_or("EIP-712 address must be a string")?;
            let addr = decode_hex_20(s)?;
            let mut word = [0u8; 32];
            word[12..32].copy_from_slice(&addr);
            Ok(word)
        }
        "bool" => {
            let b = match val {
                Value::Bool(v) => *v,
                Value::Number(n) => n.as_u64().map(|x| x != 0).ok_or("Invalid bool number")?,
                Value::String(s) => match s.trim().to_ascii_lowercase().as_str() {
                    "true" | "1" => true,
                    "false" | "0" => false,
                    _ => return Err("Invalid bool string in EIP-712"),
                },
                _ => return Err("Invalid EIP-712 bool value"),
            };
            let mut word = [0u8; 32];
            word[31] = if b { 1 } else { 0 };
            Ok(word)
        }
        "string" => {
            let s = val.as_str().ok_or("EIP-712 string value must be a string")?;
            Ok(keccak256_bytes(s.as_bytes()))
        }
        "bytes" => {
            let s = val.as_str().ok_or("EIP-712 bytes value must be a hex string")?;
            let raw = if s.trim().is_empty() || s.trim().eq_ignore_ascii_case("0x") {
                Vec::new()
            } else {
                decode_hex_str(s)?
            };
            Ok(keccak256_bytes(&raw))
        }
        other if other.starts_with("bytes") => {
            let width_str = &other[5..];
            let n = width_str.parse::<usize>().map_err(|_| "Invalid EIP-712 bytesN type")?;
            if !(1..=32).contains(&n) {
                return Err("Unsupported EIP-712 bytesN width");
            }
            let s = val.as_str().ok_or("EIP-712 bytesN value must be a hex string")?;
            let raw = decode_hex_str(s)?;
            if raw.len() > n {
                return Err("EIP-712 bytesN value exceeds declared width");
            }
            let mut word = [0u8; 32];
            word[..raw.len()].copy_from_slice(&raw);
            Ok(word)
        }
        other if other.starts_with("uint") => {
            let width_str = &other[4..];
            let m = if width_str.is_empty() {
                256usize
            } else {
                width_str.parse::<usize>().map_err(|_| "Invalid uint bit width")?
            };
            if !(8..=256).contains(&m) || m % 8 != 0 {
                return Err("Unsupported EIP-712 uint bit width");
            }
            let word = parse_u256_value(val)?;
            let keep_bytes = m / 8;
            if word[..32 - keep_bytes].iter().any(|&b| b != 0) {
                return Err("EIP-712 uint value overflows declared bit width");
            }
            Ok(word)
        }
        other if other.starts_with("int") => {
            let width_str = &other[3..];
            let m = if width_str.is_empty() {
                256usize
            } else {
                width_str.parse::<usize>().map_err(|_| "Invalid int bit width")?
            };
            if !(8..=256).contains(&m) || m % 8 != 0 {
                return Err("Unsupported EIP-712 int bit width");
            }
            parse_i256_twos_complement(val, m)
        }
        _ => Err("Unsupported EIP-712 atomic field type"),
    }
}

fn eip712_hash_struct(
    types: &BTreeMap<String, Vec<Eip712Field>>,
    type_name: &str,
    data: &Value,
    depth: usize,
) -> Result<[u8; 32], &'static str> {
    let data_obj = data.as_object().ok_or("EIP-712 struct data must be a JSON object")?;
    let fields = types.get(type_name).ok_or("Missing EIP-712 struct type definition")?;
    let encoded_type = eip712_encode_type(types, type_name)?;
    let type_hash = keccak256_bytes(encoded_type.as_bytes());

    let mut encoded = Vec::with_capacity(32 * (1 + fields.len()));
    encoded.extend_from_slice(&type_hash);
    for field in fields {
        let field_val = data_obj.get(&field.name).ok_or("Missing EIP-712 struct field value")?;
        let word = eip712_encode_value(types, &field.field_type, field_val, depth + 1)?;
        encoded.extend_from_slice(&word);
    }
    Ok(keccak256_bytes(&encoded))
}

fn compute_eip712_digest(typed_data_json: &str) -> Result<([u8; 32], [u8; 32], [u8; 32], String), &'static str> {
    if typed_data_json.is_empty() || typed_data_json.len() > 32_768 {
        return Err("Typed-data request is empty or too large");
    }
    let parsed: Eip712Payload = serde_json::from_str(typed_data_json)
        .map_err(|_| "Malformed EIP-712 typed-data JSON")?;
    if !parsed.types.contains_key("EIP712Domain") {
        return Err("EIP-712 types must include EIP712Domain");
    }
    if parsed.primary_type.trim().is_empty() || !parsed.types.contains_key(&parsed.primary_type) {
        return Err("EIP-712 primaryType is missing from types");
    }

    let domain_sep = eip712_hash_struct(&parsed.types, "EIP712Domain", &parsed.domain, 0)?;
    let struct_hash = if parsed.primary_type == "EIP712Domain" {
        domain_sep
    } else {
        eip712_hash_struct(&parsed.types, &parsed.primary_type, &parsed.message, 0)?
    };

    let mut prefixed = Vec::with_capacity(66);
    prefixed.extend_from_slice(&[0x19, 0x01]);
    prefixed.extend_from_slice(&domain_sep);
    prefixed.extend_from_slice(&struct_hash);
    let digest = keccak256_bytes(&prefixed);
    Ok((digest, domain_sep, struct_hash, parsed.primary_type))
}

pub fn compute_evm_typed_data_review_hash(typed_data_json: &str) -> Result<[u8; 32], &'static str> {
    let (_digest, domain_sep, struct_hash, primary_type) = compute_eip712_digest(typed_data_json)?;
    let pt_bytes = primary_type.as_bytes();
    let pt_len = (pt_bytes.len() as u64).to_le_bytes();
    Ok(sha256_hash_slice(&[
        b"KAZIUM_EVM_TYPED_DATA_REVIEW_V1",
        &domain_sep,
        &struct_hash,
        &pt_len,
        pt_bytes,
    ]))
}

pub fn evm_sign_typed_data_authorized(
    handle: i64,
    ticket: &str,
    network_id: &str,
    typed_data_json: &str,
) -> Result<[u8; 65], &'static str> {
    let (scalar, address) = read_evm_session_material(handle)?;
    let (digest_raw, domain_sep, struct_hash, primary_type) = compute_eip712_digest(typed_data_json)?;
    let digest = Zeroizing::new(digest_raw);
    let pt_bytes = primary_type.as_bytes();
    let pt_len = (pt_bytes.len() as u64).to_le_bytes();
    let review_hash = sha256_hash_slice(&[
        b"KAZIUM_EVM_TYPED_DATA_REVIEW_V1",
        &domain_sep,
        &struct_hash,
        &pt_len,
        pt_bytes,
    ]);
    consume_authorization_ticket(
        ticket,
        OP_EVM_TYPED_DATA,
        &address,
        network_id,
        &review_hash,
    )?;
    sign_evm_prehash_with_scalar(&scalar.0, digest.as_ref())
}

// ============================================================================
// JNI Exports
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

fn read_jstring_opt(env: &mut JNIEnv, s: &JString) -> Option<String> {
    if s.is_null() {
        None
    } else {
        env.get_string(s).ok().map(|js| js.into())
    }
}

fn jni_result_string(env: &mut JNIEnv, res: Result<String, &str>) -> jstring {
    let text = match res {
        Ok(payload) => format!("OK:{}", payload),
        Err(msg) => format!("ERR:{}", msg),
    };
    env.new_string(text)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn jni_bytes_or_throw(env: &mut JNIEnv, res: Result<Vec<u8>, &str>) -> jbyteArray {
    match res {
        Ok(bytes) => env
            .byte_array_from_slice(&bytes)
            .map(|a| a.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Err(msg) => {
            let exc = if msg.contains("ticket") || msg.contains("approval") || msg.contains("Security") {
                "java/lang/SecurityException"
            } else if msg.contains("closed") || msg.contains("expired") || msg.contains("store") {
                "java/lang/IllegalStateException"
            } else {
                "java/lang/IllegalArgumentException"
            };
            let _ = env.throw_new(exc, msg);
            std::ptr::null_mut()
        }
    }
}

// --- SigningAuthorizationManager JNI ---

#[no_mangle]
pub extern "system" fn Java_com_example_network_SigningAuthorizationManager_nativeAuthorizeSigningOperation(
    mut env: JNIEnv,
    _class: JClass,
    op_type: jint,
    wallet_identity: JString,
    network_id: JString,
    review_hash: JByteArray,
) -> jstring {
    let id_str = read_jstring_opt(&mut env, &wallet_identity).unwrap_or_default();
    let net_str = read_jstring_opt(&mut env, &network_id).unwrap_or_default();
    if review_hash.is_null() {
        return jni_result_string(&mut env, Err("Authorization review hash cannot be null"));
    }
    let hash_bytes = match env.convert_byte_array(&review_hash) {
        Ok(b) => b,
        Err(_) => return jni_result_string(&mut env, Err("Failed to read review hash bytes")),
    };
    let res = authorize_signing_operation(op_type as i32, &id_str, &net_str, &hash_bytes)
        .map(|tok| (*tok).clone());
    jni_result_string(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_SigningAuthorizationManager_nativeRevokeAuthorizationTicket(
    mut env: JNIEnv,
    _class: JClass,
    ticket: JString,
) -> jboolean {
    let t_str = read_jstring_opt(&mut env, &ticket).unwrap_or_default();
    if revoke_authorization_ticket(&t_str) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

// --- CryptoUtils (Kaspa) JNI ---

pub fn derive_and_prove_kaspa_identity(
    mnemonic: &str,
    passphrase: &str,
    custom_handle: Option<&str>,
    prefix: &str,
    timestamp_ms: i64,
) -> Result<String, &'static str> {
    let (secret, pub_key, pub_key_hex, address) =
        derive_kaspa_materials(mnemonic, passphrase, prefix)?;
    let did = format!("did:key:z6Mku{}", &pub_key_hex[..38.min(pub_key_hex.len())]);
    let handle = custom_handle
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .unwrap_or_else(|| {
            let tail = if address.len() >= 6 { &address[address.len() - 6..] } else { &address };
            format!("Kaspa Account ({})", tail)
        });
    let statement = format!("zk-identity:{}|{}|account:{}", did, address, handle);

    let mut d = Zeroizing::new(<Scalar as Reduce<k256::U256>>::reduce(
        &k256::U256::from_be_slice(&secret.0),
    ));
    drop(secret);
    if *d == Scalar::ZERO {
        return Err("Derived zero private scalar");
    }

    let mut v_bytes = Zeroizing::new([0u8; 32]);
    let mut v = Zeroizing::new(Scalar::ZERO);
    for _ in 0..16 {
        getrandom::getrandom(v_bytes.as_mut()).map_err(|_| "OS CSPRNG unavailable for ZK proof")?;
        let candidate = <Scalar as Reduce<k256::U256>>::reduce(&k256::U256::from_be_slice(v_bytes.as_ref()));
        if candidate != Scalar::ZERO {
            *v = candidate;
            break;
        }
    }
    v_bytes.zeroize();
    if *v == Scalar::ZERO {
        d.zeroize();
        return Err("Failed to sample non-zero ephemeral ZK scalar");
    }

    let r_affine = (ProjectivePoint::GENERATOR * *v).to_affine();
    let r_sec1 = r_affine.to_sec1_point(false);
    let r_bytes = r_sec1.as_bytes();
    if r_bytes.len() != 65 {
        v.zeroize();
        d.zeroize();
        return Err("Unexpected ZK commitment point encoding");
    }
    let rx = &r_bytes[1..33];
    let ry = &r_bytes[33..65];

    let stmt_bytes = statement.as_bytes();
    let mut transcript = Vec::with_capacity(96 + stmt_bytes.len());
    transcript.extend_from_slice(&pub_key);
    transcript.extend_from_slice(rx);
    transcript.extend_from_slice(ry);
    transcript.extend_from_slice(stmt_bytes);
    let chal_hash = blake2b_256(&transcript, b"ZkProofChallenge")?;
    let mut e = <Scalar as Reduce<k256::U256>>::reduce(&k256::U256::from_be_slice(&chal_hash));
    if e == Scalar::ZERO {
        e = Scalar::ONE;
    }
    let e_bytes: [u8; 32] = e.to_bytes().as_slice().try_into().map_err(|_| "Invalid challenge bytes")?;

    let s = Zeroizing::new(*v + e * *d);
    v.zeroize();
    d.zeroize();
    let s_bytes = Zeroizing::new(s.to_bytes());

    let peer_id = format!("12D3KooW{}", &pub_key_hex[..24.min(pub_key_hex.len())]);
    let ts = if timestamp_ms > 0 { timestamp_ms } else { 0 };
    let json = serde_json::json!({
        "did": did,
        "handle": handle,
        "kaspaAddress": address,
        "peerId": peer_id,
        "publicKeyHex": pub_key_hex,
        "zkProof": {
            "protocol": "Schnorr-Sigma-NIZKP-secp256k1",
            "statement": statement,
            "publicKeyHex": pub_key_hex,
            "commitmentRxHex": bytes_to_hex_lower(rx),
            "commitmentRyHex": bytes_to_hex_lower(ry),
            "challengeHex": bytes_to_hex_lower(&e_bytes),
            "responseHex": bytes_to_hex_lower(s_bytes.as_slice()),
            "timestamp": ts
        }
    });
    Ok(json.to_string())
}

#[no_mangle]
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
    let prefix_str = read_jstring_opt(&mut env, &prefix).unwrap_or_else(|| "kaspa".to_string());

    let res = derive_kaspa_public_identity(&mnemonic, &passphrase, &prefix_str)
        .map(|(pub_hex, addr)| format!("{}|{}", pub_hex, addr));
    jni_result_string(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeGenerateKaspaZkProof(
    mut env: JNIEnv,
    _class: JClass,
    mnemonic_bytes: JByteArray,
    passphrase_bytes: JByteArray,
    custom_handle: JString,
    prefix: JString,
    timestamp_ms: jlong,
) -> jstring {
    let mnemonic = match read_zeroizing_utf8_bytes(&env, &mnemonic_bytes) {
        Ok(m) => m,
        Err(e) => return jni_result_string(&mut env, Err(e)),
    };
    let passphrase = match read_zeroizing_utf8_bytes(&env, &passphrase_bytes) {
        Ok(p) => p,
        Err(e) => return jni_result_string(&mut env, Err(e)),
    };
    let handle_opt = read_jstring_opt(&mut env, &custom_handle);
    let prefix_str = read_jstring_opt(&mut env, &prefix).unwrap_or_else(|| "kaspatest".to_string());

    let res = derive_and_prove_kaspa_identity(
        &mnemonic,
        &passphrase,
        handle_opt.as_deref(),
        &prefix_str,
        timestamp_ms as i64,
    );
    jni_result_string(&mut env, res)
}

#[no_mangle]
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
    let prefix_str = read_jstring_opt(&mut env, &prefix).unwrap_or_else(|| "kaspa".to_string());
    let expected_opt = read_jstring_opt(&mut env, &expected_pubkey_hex);

    let res = open_kaspa_session(&mnemonic, &passphrase, &prefix_str, expected_opt.as_deref())
        .map(|(handle, pub_hex, addr)| format!("{}|{}|{}", handle, pub_hex, addr));
    jni_result_string(&mut env, res)
}

/// Raw-hash signing oracle permanently disabled.
#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeKaspaSignSighash(
    mut env: JNIEnv,
    _class: JClass,
    _handle: jlong,
    _sighash32: JByteArray,
) -> jstring {
    let _ = env.throw_new(
        "java/lang/SecurityException",
        "Direct raw-hash signing is disabled; use ticket-authorized structured signing",
    );
    std::ptr::null_mut()
}

/// Un-ticketed personal message oracle permanently disabled.
#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeKaspaSignPersonalMessage(
    mut env: JNIEnv,
    _class: JClass,
    _handle: jlong,
    _message_bytes: JByteArray,
) -> jstring {
    let _ = env.throw_new(
        "java/lang/SecurityException",
        "Un-ticketed personal message signing is disabled; provide an authorization ticket",
    );
    std::ptr::null_mut()
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeComputeKaspaTxReviewHash(
    mut env: JNIEnv,
    _class: JClass,
    tx_json: JByteArray,
    sign_inputs_json: JByteArray,
) -> jbyteArray {
    let tx_str = match read_zeroizing_utf8_bytes(&env, &tx_json) {
        Ok(value) => value,
        Err(err) => return jni_bytes_or_throw(&mut env, Err(err)),
    };
    let si_str = match read_zeroizing_utf8_bytes(&env, &sign_inputs_json) {
        Ok(value) => value,
        Err(err) => return jni_bytes_or_throw(&mut env, Err(err)),
    };
    let res = compute_kaspa_tx_review_hash(&tx_str, &si_str).map(|h| h.to_vec());
    jni_bytes_or_throw(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeComputeKaspaPersonalMessageReviewHash(
    mut env: JNIEnv,
    _class: JClass,
    message_bytes: JByteArray,
) -> jbyteArray {
    if message_bytes.is_null() {
        return jni_bytes_or_throw(&mut env, Err("Message byte array cannot be null"));
    }
    let bytes = match env.convert_byte_array(&message_bytes) {
        Ok(b) => b,
        Err(_) => return jni_bytes_or_throw(&mut env, Err("Failed to read message bytes")),
    };
    let res = compute_kaspa_personal_message_review_hash(&bytes).map(|h| h.to_vec());
    jni_bytes_or_throw(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeKaspaSignTransactionAuthorized(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    ticket: JString,
    network_id: JString,
    tx_json: JByteArray,
    sign_inputs_json: JByteArray,
) -> jstring {
    let ticket_str = read_jstring_opt(&mut env, &ticket).unwrap_or_default();
    let net_str = read_jstring_opt(&mut env, &network_id).unwrap_or_default();
    let tx_str = match read_zeroizing_utf8_bytes(&env, &tx_json) {
        Ok(value) => value,
        Err(err) => return jni_result_string(&mut env, Err(err)),
    };
    let si_str = match read_zeroizing_utf8_bytes(&env, &sign_inputs_json) {
        Ok(value) => value,
        Err(err) => return jni_result_string(&mut env, Err(err)),
    };
    let res = kaspa_sign_transaction_authorized(handle as i64, &ticket_str, &net_str, &tx_str, &si_str);
    jni_result_string(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeKaspaSignPersonalMessageAuthorized(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    ticket: JString,
    network_id: JString,
    message_bytes: JByteArray,
) -> jstring {
    let ticket_str = read_jstring_opt(&mut env, &ticket).unwrap_or_default();
    let net_str = read_jstring_opt(&mut env, &network_id).unwrap_or_default();
    if message_bytes.is_null() {
        return jni_result_string(&mut env, Err("Message byte array cannot be null"));
    }
    let bytes = match env.convert_byte_array(&message_bytes) {
        Ok(b) => Zeroizing::new(b),
        Err(_) => return jni_result_string(&mut env, Err("Failed to read message bytes")),
    };
    let res = kaspa_sign_personal_message_authorized(handle as i64, &ticket_str, &net_str, &bytes);
    jni_result_string(&mut env, res)
}

#[no_mangle]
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

// --- EvmWalletEngine JNI ---

#[no_mangle]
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

#[no_mangle]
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
    let expected_opt = read_jstring_opt(&mut env, &expected_address);

    let res = open_evm_session(&mnemonic, &passphrase, expected_opt.as_deref())
        .map(|(handle, addr)| format!("{}|{}", handle, addr));
    jni_result_string(&mut env, res)
}

/// Raw-hash EVM signing oracle permanently disabled.
#[no_mangle]
pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeEvmSignRawHash(
    mut env: JNIEnv,
    _class: JClass,
    _handle: jlong,
    _hash32: JByteArray,
) -> jbyteArray {
    let _ = env.throw_new(
        "java/lang/SecurityException",
        "Direct raw-hash signing is disabled; use ticket-authorized structured signing",
    );
    std::ptr::null_mut()
}

/// Un-ticketed prefixed message signing oracle permanently disabled.
#[no_mangle]
pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeEvmSignPrefixedMessage(
    mut env: JNIEnv,
    _class: JClass,
    _handle: jlong,
    _message_bytes: JByteArray,
) -> jbyteArray {
    let _ = env.throw_new(
        "java/lang/SecurityException",
        "Un-ticketed personal_sign is disabled; provide an authorization ticket",
    );
    std::ptr::null_mut()
}

#[no_mangle]
pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeComputeEvmTxReviewHash(
    mut env: JNIEnv,
    _class: JClass,
    chain_id: jlong,
    tx_json: JString,
    expected_from: JString,
) -> jbyteArray {
    let tx_str = read_jstring_opt(&mut env, &tx_json).unwrap_or_default();
    let from_opt = read_jstring_opt(&mut env, &expected_from);
    let cid = if chain_id <= 0 {
        return jni_bytes_or_throw(&mut env, Err("EVM chainId must be positive"));
    } else {
        chain_id as u64
    };
    let res = compute_evm_tx_review_hash(cid, &tx_str, from_opt.as_deref()).map(|h| h.to_vec());
    jni_bytes_or_throw(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeComputeEvmPersonalMessageReviewHash(
    mut env: JNIEnv,
    _class: JClass,
    message_bytes: JByteArray,
) -> jbyteArray {
    if message_bytes.is_null() {
        return jni_bytes_or_throw(&mut env, Err("Message byte array cannot be null"));
    }
    let bytes = match env.convert_byte_array(&message_bytes) {
        Ok(b) => b,
        Err(_) => return jni_bytes_or_throw(&mut env, Err("Failed to read message bytes")),
    };
    let res = compute_evm_personal_message_review_hash(&bytes).map(|h| h.to_vec());
    jni_bytes_or_throw(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeComputeEvmTypedDataReviewHash(
    mut env: JNIEnv,
    _class: JClass,
    typed_data_json: JString,
) -> jbyteArray {
    let td_str = read_jstring_opt(&mut env, &typed_data_json).unwrap_or_default();
    let res = compute_evm_typed_data_review_hash(&td_str).map(|h| h.to_vec());
    jni_bytes_or_throw(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeComputeEvmEthMessageReviewHash(
    mut env: JNIEnv,
    _class: JClass,
    message_bytes: JByteArray,
) -> jbyteArray {
    if message_bytes.is_null() {
        return jni_bytes_or_throw(&mut env, Err("Message byte array cannot be null"));
    }
    let bytes = match env.convert_byte_array(&message_bytes) {
        Ok(b) => b,
        Err(_) => return jni_bytes_or_throw(&mut env, Err("Failed to read message bytes")),
    };
    let res = compute_evm_eth_message_review_hash(&bytes).map(|h| h.to_vec());
    jni_bytes_or_throw(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeEvmSignTransactionAuthorized(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    ticket: JString,
    network_id: JString,
    chain_id: jlong,
    tx_json: JString,
) -> jbyteArray {
    let ticket_str = read_jstring_opt(&mut env, &ticket).unwrap_or_default();
    let net_str = read_jstring_opt(&mut env, &network_id).unwrap_or_default();
    let tx_str = read_jstring_opt(&mut env, &tx_json).unwrap_or_default();
    if chain_id <= 0 {
        return jni_bytes_or_throw(&mut env, Err("EVM chainId must be positive"));
    }
    let res = evm_sign_transaction_authorized(handle as i64, &ticket_str, &net_str, chain_id as u64, &tx_str);
    jni_bytes_or_throw(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeEvmSignPrefixedMessageAuthorized(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    ticket: JString,
    network_id: JString,
    message_bytes: JByteArray,
) -> jbyteArray {
    let ticket_str = read_jstring_opt(&mut env, &ticket).unwrap_or_default();
    let net_str = read_jstring_opt(&mut env, &network_id).unwrap_or_default();
    if message_bytes.is_null() {
        return jni_bytes_or_throw(&mut env, Err("Message byte array cannot be null"));
    }
    let bytes = match env.convert_byte_array(&message_bytes) {
        Ok(b) => Zeroizing::new(b),
        Err(_) => return jni_bytes_or_throw(&mut env, Err("Failed to read message bytes")),
    };
    let res = evm_sign_prefixed_message_authorized(handle as i64, &ticket_str, &net_str, &bytes)
        .map(|sig| sig.to_vec());
    jni_bytes_or_throw(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeEvmSignTypedDataAuthorized(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    ticket: JString,
    network_id: JString,
    typed_data_json: JString,
) -> jbyteArray {
    let ticket_str = read_jstring_opt(&mut env, &ticket).unwrap_or_default();
    let net_str = read_jstring_opt(&mut env, &network_id).unwrap_or_default();
    let td_str = read_jstring_opt(&mut env, &typed_data_json).unwrap_or_default();
    let res = evm_sign_typed_data_authorized(handle as i64, &ticket_str, &net_str, &td_str)
        .map(|sig| sig.to_vec());
    jni_bytes_or_throw(&mut env, res)
}

#[no_mangle]
pub extern "system" fn Java_com_example_dapp_EvmWalletEngine_nativeEvmSignEthMessageAuthorized(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    ticket: JString,
    network_id: JString,
    message_bytes: JByteArray,
) -> jbyteArray {
    let ticket_str = read_jstring_opt(&mut env, &ticket).unwrap_or_default();
    let net_str = read_jstring_opt(&mut env, &network_id).unwrap_or_default();
    if message_bytes.is_null() {
        return jni_bytes_or_throw(&mut env, Err("Message byte array cannot be null"));
    }
    let bytes = match env.convert_byte_array(&message_bytes) {
        Ok(b) => Zeroizing::new(b),
        Err(_) => return jni_bytes_or_throw(&mut env, Err("Failed to read message bytes")),
    };
    let res = evm_sign_eth_message_authorized(handle as i64, &ticket_str, &net_str, &bytes)
        .map(|sig| sig.to_vec());
    jni_bytes_or_throw(&mut env, res)
}

#[no_mangle]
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

#[cfg(test)]
mod tests {
    use super::*;
    use k256::schnorr::VerifyingKey;

    const BIP39_TEST_MNEMONIC: &str =
        "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about";

    fn decode_hex_test(s: &str) -> Vec<u8> {
        decode_hex_str(s).unwrap()
    }

    #[test]
    fn test_blake2b_256_vectors_match_rfc7693() {
        let digest_abc = blake2b_256(b"abc", b"").unwrap();
        assert_eq!(
            bytes_to_hex_lower(&digest_abc),
            "bddd813c634239723171ef3fee98579b94964e3bb1cb3e427262c8c068d52319"
        );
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
    fn test_kaspa_identity_matches_rusty_kaspa_standard_bip44_vector() {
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
    fn test_ticket_enforces_single_use_expiry_revocation_and_context_binding() {
        let (handle, pub_hex, _) =
            open_kaspa_session(BIP39_TEST_MNEMONIC, "", "kaspa", None).unwrap();
        let msg = b"Bind ticket to this exact message";
        let review_hash = compute_kaspa_personal_message_review_hash(msg).unwrap();

        let ticket = authorize_signing_operation(
            OP_KASPA_PERSONAL_MSG,
            &pub_hex,
            "mainnet",
            &review_hash,
        )
        .unwrap();

        // Wrong network burns the single-use ticket
        let wrong_net = kaspa_sign_personal_message_authorized(handle, &ticket, "testnet-10", msg);
        assert!(wrong_net.is_err());
        assert!(kaspa_sign_personal_message_authorized(handle, &ticket, "mainnet", msg).is_err());

        // Modified message after approval burns the fresh ticket
        let ticket2 = authorize_signing_operation(
            OP_KASPA_PERSONAL_MSG,
            &pub_hex,
            "mainnet",
            &review_hash,
        )
        .unwrap();
        assert!(kaspa_sign_personal_message_authorized(
            handle,
            &ticket2,
            "mainnet",
            b"Tampered message"
        )
        .is_err());
        assert!(kaspa_sign_personal_message_authorized(handle, &ticket2, "mainnet", msg).is_err());

        // Revoked ticket fails
        let ticket3 = authorize_signing_operation(
            OP_KASPA_PERSONAL_MSG,
            &pub_hex,
            "mainnet",
            &review_hash,
        )
        .unwrap();
        assert!(revoke_authorization_ticket(&ticket3));
        assert!(!revoke_authorization_ticket(&ticket3));
        assert!(kaspa_sign_personal_message_authorized(handle, &ticket3, "mainnet", msg).is_err());

        // Expired ticket fails & gets pruned
        let ticket4 = authorize_signing_operation(
            OP_KASPA_PERSONAL_MSG,
            &pub_hex,
            "mainnet",
            &review_hash,
        )
        .unwrap();
        {
            let mut store = ticket_store().lock().unwrap();
            store.get_mut(&*ticket4).unwrap().created_at =
                Instant::now() - TICKET_TTL - Duration::from_secs(5);
        }
        assert!(kaspa_sign_personal_message_authorized(handle, &ticket4, "mainnet", msg).is_err());

        // Valid single-use execution succeeds, then replay fails
        let ticket5 = authorize_signing_operation(
            OP_KASPA_PERSONAL_MSG,
            &pub_hex,
            "mainnet",
            &review_hash,
        )
        .unwrap();
        let sig_hex = kaspa_sign_personal_message_authorized(handle, &ticket5, "mainnet", msg).unwrap();
        assert_eq!(sig_hex.len(), 128);
        let personal_hash = blake2b_256(msg, b"PersonalMessageSigningHash").unwrap();
        let vk = VerifyingKey::from_bytes(&FieldBytes::try_from(decode_hex_test(&pub_hex).as_slice()).unwrap()).unwrap();
        let sig = k256::schnorr::Signature::try_from(decode_hex_test(&sig_hex).as_slice()).unwrap();
        vk.verify_raw(&personal_hash, &sig).unwrap();

        // Replay must fail
        assert!(kaspa_sign_personal_message_authorized(handle, &ticket5, "mainnet", msg).is_err());
        assert!(close_session(handle));
    }

    #[test]
    fn test_kaspa_tx_reconstruction_and_signing_v0_and_v1_and_tamper_rejection() {
        let (handle, pub_hex, _) =
            open_kaspa_session(BIP39_TEST_MNEMONIC, "", "kaspa", None).unwrap();
        let user_script = format!("20{}ac", pub_hex);
        let tx_json = serde_json::json!({
            "version": 1,
            "inputs": [{
                "previousOutpoint": { "transactionId": "11".repeat(32), "index": 0 },
                "sequence": 0,
                "sigOpCount": 1,
                "utxoEntry": {
                    "amount": "100000000",
                    "scriptPublicKey": { "version": 0, "script": user_script }
                }
            }],
            "outputs": [{
                "amount": "99000000",
                "scriptPublicKey": { "version": 0, "script": user_script },
                "covenant": { "covenantId": "ab".repeat(32), "authorizingInput": 0 }
            }],
            "lockTime": 0,
            "subnetworkId": "00".repeat(20),
            "gas": 0,
            "payload": ""
        })
        .to_string();
        let sign_inputs_json = r#"[{"index":0,"sighashType":1}]"#;

        let review_hash = compute_kaspa_tx_review_hash(&tx_json, sign_inputs_json).unwrap();
        let ticket = authorize_signing_operation(
            OP_KASPA_TX,
            &pub_hex,
            "mainnet",
            &review_hash,
        )
        .unwrap();

        // Mutated output amount must be rejected AND burn ticket
        let tampered_tx = tx_json.replace("99000000", "98000000");
        assert!(kaspa_sign_transaction_authorized(
            handle,
            &ticket,
            "mainnet",
            &tampered_tx,
            sign_inputs_json
        )
        .is_err());
        assert!(kaspa_sign_transaction_authorized(
            handle,
            &ticket,
            "mainnet",
            &tx_json,
            sign_inputs_json
        )
        .is_err());

        // Re-authorize and sign exact tx
        let ticket_ok = authorize_signing_operation(
            OP_KASPA_TX,
            &pub_hex,
            "mainnet",
            &review_hash,
        )
        .unwrap();
        let signed_res: Value = serde_json::from_str(
            &kaspa_sign_transaction_authorized(
                handle,
                &ticket_ok,
                "mainnet",
                &tx_json,
                sign_inputs_json,
            )
            .unwrap(),
        )
        .unwrap();
        let tx_id = signed_res["txId"].as_str().unwrap();
        assert_eq!(tx_id.len(), 64);
        let sig_hex = signed_res["signatures"][0]["signatureHex"].as_str().unwrap();
        assert_eq!(sig_hex.len(), 128);

        let (parsed_tx, _) = parse_kaspa_tx_and_sign_inputs(&tx_json, sign_inputs_json).unwrap();
        let sighash = calc_kaspa_sighash(&parsed_tx, 0, KASPA_SIGHASH_ALL).unwrap();
        let vk = VerifyingKey::from_bytes(&FieldBytes::try_from(decode_hex_test(&pub_hex).as_slice()).unwrap()).unwrap();
        let sig = k256::schnorr::Signature::try_from(decode_hex_test(sig_hex).as_slice()).unwrap();
        vk.verify_raw(&sighash, &sig).unwrap();

        // Version 0 tx with covenant must fail validation
        let v0_cov = tx_json.replace("\"version\":1", "\"version\":0");
        assert!(compute_kaspa_tx_review_hash(&v0_cov, sign_inputs_json).is_err());

        assert!(close_session(handle));
        let ticket_closed = authorize_signing_operation(
            OP_KASPA_TX,
            &pub_hex,
            "mainnet",
            &review_hash,
        )
        .unwrap();
        assert!(kaspa_sign_transaction_authorized(
            handle,
            &ticket_closed,
            "mainnet",
            &tx_json,
            sign_inputs_json
        )
        .is_err());
        revoke_authorization_ticket(&ticket_closed);
    }

    #[test]
    fn test_evm_tx_typed_data_and_messages_with_ticket_binding() {
        let addr = derive_evm_address(BIP39_TEST_MNEMONIC, "").unwrap();
        assert_eq!(addr, "0x9858effd232b4033e47d90003d41ec34ecaeda94");
        let (handle, _) = open_evm_session(BIP39_TEST_MNEMONIC, "", Some(&addr)).unwrap();

        // EIP-1559 tx
        let tx1559 = serde_json::json!({
            "from": addr,
            "to": "0x1111111111111111111111111111111111111111",
            "nonce": "0x2",
            "gas": "0x5208",
            "maxPriorityFeePerGas": "0x3b9aca00",
            "maxFeePerGas": "0x5d21dba00",
            "value": "0x38d7ea4c68000",
            "data": "0x"
        })
        .to_string();
        let rh_tx = compute_evm_tx_review_hash(202555, &tx1559, Some(&addr)).unwrap();
        let tk_tx = authorize_signing_operation(OP_EVM_TX, &addr, "evm:202555", &rh_tx).unwrap();
        let raw_tx = evm_sign_transaction_authorized(handle, &tk_tx, "evm:202555", 202555, &tx1559).unwrap();
        assert_eq!(raw_tx[0], 0x02);

        // Cross-wallet substitution rejected
        let rh_msg = compute_evm_personal_message_review_hash(b"EVM Ticket Test").unwrap();
        let tk_other = authorize_signing_operation(
            OP_EVM_PERSONAL_MSG,
            "0x1111111111111111111111111111111111111111",
            "evm:202555",
            &rh_msg,
        )
        .unwrap();
        assert!(evm_sign_prefixed_message_authorized(
            handle,
            &tk_other,
            "evm:202555",
            b"EVM Ticket Test"
        )
        .is_err());

        // EIP-712 typed data with arrays & nested struct
        let td = serde_json::json!({
            "types": {
                "EIP712Domain": [
                    { "name": "name", "type": "string" },
                    { "name": "version", "type": "string" },
                    { "name": "chainId", "type": "uint256" }
                ],
                "Person": [
                    { "name": "name", "type": "string" },
                    { "name": "wallet", "type": "address" }
                ],
                "Mail": [
                    { "name": "from", "type": "Person" },
                    { "name": "to", "type": "Person[]" },
                    { "name": "contents", "type": "string" }
                ]
            },
            "primaryType": "Mail",
            "domain": {
                "name": "Kazium Mail",
                "version": "1",
                "chainId": 202555
            },
            "message": {
                "from": { "name": "Alice", "wallet": addr },
                "to": [{ "name": "Bob", "wallet": "0x2222222222222222222222222222222222222222" }],
                "contents": "Hello Kazium"
            }
        })
        .to_string();
        let rh_td = compute_evm_typed_data_review_hash(&td).unwrap();
        let tk_td = authorize_signing_operation(OP_EVM_TYPED_DATA, &addr, "evm:202555", &rh_td).unwrap();
        let sig_td = evm_sign_typed_data_authorized(handle, &tk_td, "evm:202555", &td).unwrap();
        let (digest, _, _, _) = compute_eip712_digest(&td).unwrap();
        let rec_id = k256::ecdsa::RecoveryId::try_from(sig_td[64] - 27).unwrap();
        let sig = k256::ecdsa::Signature::from_slice(&sig_td[..64]).unwrap();
        let vk = k256::ecdsa::VerifyingKey::recover_from_prehash(&digest, &sig, rec_id).unwrap();
        let unc = vk.to_sec1_point(false);
        let recovered_addr = format!("0x{}", bytes_to_hex_lower(&keccak256_bytes(&unc.as_bytes()[1..65])[12..32]));
        assert_eq!(recovered_addr, addr);

        assert!(close_session(handle));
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

    #[test]
    fn test_eip712_signed_integer_min_and_underflow_bounds() {
        let min_i8 = parse_i256_twos_complement(&Value::Number((-128).into()), 8).unwrap();
        assert_eq!(min_i8[31], 0x80);
        assert_eq!(min_i8[0], 0xff);
        assert!(parse_i256_twos_complement(&Value::Number((-129).into()), 8).is_err());
        assert!(parse_i256_twos_complement(&Value::Number(128.into()), 8).is_err());

        let min_i256 = Value::String(
            "-57896044618658097711785492504343953926634992332820282019728792003956564819968".to_string(),
        );
        let parsed = parse_i256_twos_complement(&min_i256, 256).unwrap();
        assert_eq!(parsed[0], 0x80);
        assert!(parsed[1..].iter().all(|&b| b == 0));

        let underflow_i256 = Value::String(
            "-57896044618658097711785492504343953926634992332820282019728792003956564819969".to_string(),
        );
        assert!(parse_i256_twos_complement(&underflow_i256, 256).is_err());
    }

    #[test]
    fn test_kaspa_v1_compute_budget_tamper_and_p2sh_reconstruction() {
        let (handle, pub_hex, _) =
            open_kaspa_session(BIP39_TEST_MNEMONIC, "", "kaspa", None).unwrap();
        let redeem = decode_hex_test(&format!("20{}ac", pub_hex));
        let redeem_hash = blake2b_256(&redeem, b"").unwrap();
        let p2sh_script = format!("aa20{}87", bytes_to_hex_lower(&redeem_hash));

        let tx_json = serde_json::json!({
            "version": 1,
            "inputs": [{
                "previousOutpoint": { "transactionId": "22".repeat(32), "index": 1 },
                "sequence": 0,
                "sigOpCount": 0,
                "computeBudget": 1200,
                "utxoEntry": {
                    "amount": "50000000",
                    "scriptPublicKey": { "version": 0, "script": p2sh_script }
                }
            }],
            "outputs": [{
                "amount": "49000000",
                "scriptPublicKey": { "version": 0, "script": format!("20{}ac", pub_hex) }
            }],
            "lockTime": 0,
            "subnetworkId": "00".repeat(20),
            "gas": 0,
            "payload": ""
        })
        .to_string();
        let sign_inputs_json = serde_json::json!([{
            "index": 0,
            "sighashType": 1,
            "redeemScript": format!("20{}ac", pub_hex)
        }])
        .to_string();

        let review_hash = compute_kaspa_tx_review_hash(&tx_json, &sign_inputs_json).unwrap();
        let ticket = authorize_signing_operation(OP_KASPA_TX, &pub_key_hex_helper(&pub_hex), "mainnet", &review_hash).unwrap();
        let tampered = tx_json.replace("\"computeBudget\":1200", "\"computeBudget\":9999");
        assert!(kaspa_sign_transaction_authorized(handle, &ticket, "mainnet", &tampered, &sign_inputs_json).is_err());

        // Mint fresh ticket and sign exact tx -> produces signatureScript + serializedBytes + txHash + calculatedMass
        let ticket_ok = authorize_signing_operation(OP_KASPA_TX, &pub_hex, "mainnet", &review_hash).unwrap();
        let signed: Value = serde_json::from_str(
            &kaspa_sign_transaction_authorized(handle, &ticket_ok, "mainnet", &tx_json, &sign_inputs_json).unwrap(),
        )
        .unwrap();
        assert_eq!(signed["txHash"].as_str().unwrap().len(), 64);
        assert!(signed["serializedBytes"].as_str().unwrap().len() > 100);
        assert!(signed["calculatedMass"].as_u64().unwrap() >= 1200);
        let sig_script = signed["signatures"][0]["signatureScript"].as_str().unwrap();
        assert!(sig_script.starts_with("41"));
        assert!(sig_script.ends_with(&format!("20{}ac", pub_hex)));
        assert!(close_session(handle));
    }

    fn pub_key_hex_helper(s: &str) -> String {
        s.to_string()
    }

    #[test]
    fn test_native_kaspa_zk_proof_identity_generation() {
        let json_str = derive_and_prove_kaspa_identity(
            BIP39_TEST_MNEMONIC,
            "",
            Some("Test User"),
            "kaspatest",
            1_700_000_000_000,
        )
        .unwrap();
        let v: Value = serde_json::from_str(&json_str).unwrap();
        let zk = &v["zkProof"];
        let pk = decode_hex_test(zk["publicKeyHex"].as_str().unwrap());
        let rx = decode_hex_test(zk["commitmentRxHex"].as_str().unwrap());
        let ry = decode_hex_test(zk["commitmentRyHex"].as_str().unwrap());
        let chal = decode_hex_test(zk["challengeHex"].as_str().unwrap());
        let resp = decode_hex_test(zk["responseHex"].as_str().unwrap());
        assert_eq!(pk.len(), 32);
        assert_eq!(rx.len(), 32);
        assert_eq!(ry.len(), 32);
        assert_eq!(chal.len(), 32);
        assert_eq!(resp.len(), 32);

        // Verify Schnorr ZKP relation: s * G == R + e * P (with even-y P)
        let mut p_sec1 = [0u8; 33];
        p_sec1[0] = 0x02;
        p_sec1[1..33].copy_from_slice(&pk);
        let p_affine = k256::AffinePoint::from(
            k256::PublicKey::from_sec1_bytes(&p_sec1).unwrap().as_affine(),
        );
        let mut r_sec1 = [0u8; 65];
        r_sec1[0] = 0x04;
        r_sec1[1..33].copy_from_slice(&rx);
        r_sec1[33..65].copy_from_slice(&ry);
        let r_affine = k256::AffinePoint::from(
            k256::PublicKey::from_sec1_bytes(&r_sec1).unwrap().as_affine(),
        );
        let s_scalar = <Scalar as Reduce<k256::U256>>::reduce(&k256::U256::from_be_slice(&resp));
        let e_scalar = <Scalar as Reduce<k256::U256>>::reduce(&k256::U256::from_be_slice(&chal));
        let lhs = (ProjectivePoint::GENERATOR * s_scalar).to_affine();
        let rhs = (ProjectivePoint::from(r_affine) + ProjectivePoint::from(p_affine) * e_scalar).to_affine();
        assert_eq!(lhs, rhs);
    }
}
