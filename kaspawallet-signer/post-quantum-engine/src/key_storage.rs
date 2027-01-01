//! Versioned encrypted storage for SLH-DSA private keys.
//! Platform protection must use Android Keystore AES-GCM on Android.

use zeroize::Zeroizing;
use crate::slh_dsa::{SigningKey, SlhDsaError, VerifyingKey};

const MAGIC: &[u8; 8] = b"KASPAPQK";
const VERSION: u16 = 1;
const ALGORITHM: &[u8] = b"SLH-DSA-SHAKE-256f";
const SK_LEN: usize = 128;

/// Platform adapter. Android production implementations must use a
/// non-exportable Keystore AES-GCM key and a fresh unique 96-bit nonce per seal.
pub trait KeyProtector {
    fn seal(&self, aad: &[u8], plaintext: &[u8]) -> Result<Vec<u8>, ProtectorError>;
    fn open(&self, aad: &[u8], ciphertext: &[u8]) -> Result<Vec<u8>, ProtectorError>;
}

#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub enum ProtectorError { Unavailable, AuthenticationFailed, InvalidOutput }
impl core::fmt::Display for ProtectorError {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        f.write_str(match self {
            Self::Unavailable => "platform key protector unavailable",
            Self::AuthenticationFailed => "encrypted key authentication failed",
            Self::InvalidOutput => "platform key protector returned malformed output",
        })
    }
}
impl std::error::Error for ProtectorError {}

#[derive(Debug)]
pub enum KeyStorageError {
    Protector(ProtectorError), InvalidEnvelope, UnsupportedVersion,
    InvalidPrivateKey, SigningKey(SlhDsaError),
}
impl core::fmt::Display for KeyStorageError {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        match self {
            Self::Protector(e) => write!(f, "{e}"),
            Self::InvalidEnvelope => f.write_str("invalid encrypted key envelope"),
            Self::UnsupportedVersion => f.write_str("unsupported encrypted key version"),
            Self::InvalidPrivateKey => f.write_str("stored SLH-DSA private key failed integrity validation"),
            Self::SigningKey(e) => write!(f, "{e}"),
        }
    }
}
impl std::error::Error for KeyStorageError {}
impl From<ProtectorError> for KeyStorageError {
    fn from(e: ProtectorError) -> Self { Self::Protector(e) }
}

/// Seal a private key. The platform protector owns nonce generation and AEAD.
pub fn seal_signing_key(key: &SigningKey, protector: &impl KeyProtector) -> Result<Vec<u8>, KeyStorageError> {
    let plaintext = Zeroizing::new(key.export_private_key());
    let aad = header_without_length();
    let ciphertext = protector.seal(&aad, plaintext.as_ref())?;
    if ciphertext.len() < 28 || ciphertext.len() > SK_LEN + 64 {
        return Err(KeyStorageError::Protector(ProtectorError::InvalidOutput));
    }
    let len = u32::try_from(ciphertext.len()).map_err(|_| KeyStorageError::InvalidEnvelope)?;
    let mut out = aad;
    out.extend_from_slice(&len.to_be_bytes());
    out.extend_from_slice(&ciphertext);
    Ok(out)
}

/// Authenticate and restore a private key. The FIPS 205 decoder recomputes
/// the public root, rejecting corrupted seed/root combinations.
pub fn open_signing_key(envelope: &[u8], protector: &impl KeyProtector) -> Result<(SigningKey, VerifyingKey), KeyStorageError> {
    let aad_len = 8 + 2 + 1 + 1 + ALGORITHM.len();
    if envelope.len() < aad_len + 4 { return Err(KeyStorageError::InvalidEnvelope); }
    if &envelope[..8] != MAGIC { return Err(KeyStorageError::InvalidEnvelope); }
    if u16::from_be_bytes([envelope[8], envelope[9]]) != VERSION {
        return Err(KeyStorageError::UnsupportedVersion);
    }
    if envelope[10] != 1 || envelope[11] as usize != ALGORITHM.len()
        || &envelope[12..aad_len] != ALGORITHM {
        return Err(KeyStorageError::InvalidEnvelope);
    }
    let declared = u32::from_be_bytes(envelope[aad_len..aad_len + 4].try_into().unwrap()) as usize;
    if declared != envelope.len() - aad_len - 4 || !(28..=SK_LEN + 64).contains(&declared) {
        return Err(KeyStorageError::InvalidEnvelope);
    }
    let plaintext = Zeroizing::new(protector.open(&envelope[..aad_len], &envelope[aad_len + 4..])?);
    if plaintext.len() != SK_LEN { return Err(KeyStorageError::InvalidPrivateKey); }
    let bytes: [u8; SK_LEN] = plaintext.as_slice().try_into().map_err(|_| KeyStorageError::InvalidPrivateKey)?;
    SigningKey::import_private_key(bytes).map_err(|_| KeyStorageError::InvalidPrivateKey)
}

fn header_without_length() -> Vec<u8> {
    let mut out = Vec::with_capacity(12 + ALGORITHM.len());
    out.extend_from_slice(MAGIC);
    out.extend_from_slice(&VERSION.to_be_bytes());
    out.push(1); // platform AEAD suite: AES-256-GCM
    out.push(ALGORITHM.len() as u8);
    out.extend_from_slice(ALGORITHM);
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use aes_gcm::{aead::{Aead, KeyInit, Payload}, Aes256Gcm, Nonce};
    use zeroize::Zeroizing;

    struct TestProtector(Zeroizing<[u8; 32]>);
    impl TestProtector { fn new() -> Self { Self(Zeroizing::new([0x42; 32])) } }
    impl KeyProtector for TestProtector {
        fn seal(&self, aad: &[u8], plaintext: &[u8]) -> Result<Vec<u8>, ProtectorError> {
            let cipher = Aes256Gcm::new_from_slice(self.0.as_ref()).map_err(|_| ProtectorError::Unavailable)?;
            let nonce = [0x19; 12]; // test only; never use a fixed nonce in production
            let encrypted = cipher.encrypt(Nonce::from_slice(&nonce), Payload { msg: plaintext, aad })
                .map_err(|_| ProtectorError::Unavailable)?;
            let mut out = nonce.to_vec(); out.extend_from_slice(&encrypted); Ok(out)
        }
        fn open(&self, aad: &[u8], input: &[u8]) -> Result<Vec<u8>, ProtectorError> {
            if input.len() < 28 { return Err(ProtectorError::AuthenticationFailed); }
            let cipher = Aes256Gcm::new_from_slice(self.0.as_ref()).map_err(|_| ProtectorError::Unavailable)?;
            cipher.decrypt(Nonce::from_slice(&input[..12]), Payload { msg: &input[12..], aad })
                .map_err(|_| ProtectorError::AuthenticationFailed)
        }
    }

    #[test]
    fn encrypted_key_round_trip_and_tamper_rejection() {
        let protector = TestProtector::new();
        let (key, public) = SigningKey::generate().unwrap();
        let envelope = seal_signing_key(&key, &protector).unwrap();
        let (restored, restored_public) = open_signing_key(&envelope, &protector).unwrap();
        assert_eq!(public, restored_public);
        let message = b"storage recovery test";
        let signature = restored.sign(message).unwrap();
        restored_public.verify(message, &signature).unwrap();
        let mut corrupted = envelope;
        *corrupted.last_mut().unwrap() ^= 1;
        assert!(matches!(open_signing_key(&corrupted, &protector),
            Err(KeyStorageError::Protector(ProtectorError::AuthenticationFailed))));
    }

    #[test]
    fn wrong_key_cannot_restore() {
        let (key, _) = SigningKey::generate().unwrap();
        let envelope = seal_signing_key(&key, &TestProtector::new()).unwrap();
        let wrong = TestProtector(Zeroizing::new([0x43; 32]));
        assert!(open_signing_key(&envelope, &wrong).is_err());
    }
}
