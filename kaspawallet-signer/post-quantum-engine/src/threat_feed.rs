//! Authenticated threat-feed payload verification.
//!
//! The trusted public key MUST come from an authenticated enrollment or
//! platform trust store. Never accept a key carried only by the feed envelope.
//! The verifier checks the exact payload bytes; callers must not parse and
//! re-serialize JSON before verification.

use crate::slh_dsa::{SlhDsaError, VerifyingKey, PUBLIC_KEY_LEN};

/// Domain separation for threat-feed signatures; not interchangeable with
/// transaction authorization or other wallet signing contexts.
pub const THREAT_FEED_CONTEXT: &[u8] = b"kaspa-wallet/threat-feed/v1";

/// Verify a feed's exact payload bytes against a previously enrolled trust key.
///
/// The caller is responsible for obtaining `trusted_public_key` from a
/// trusted enrollment/rotation mechanism. This function does not establish
/// trust in an arbitrary key supplied by a remote feed.
pub fn verify_signed_threat_feed(
    payload: &[u8],
    signature: &[u8],
    trusted_public_key: &[u8; PUBLIC_KEY_LEN],
) -> Result<(), SlhDsaError> {
    let key = VerifyingKey::from_bytes(*trusted_public_key)?;
    key.verify_with_context(payload, signature, THREAT_FEED_CONTEXT)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::slh_dsa::SigningKey;

    #[test]
    fn accepts_payload_signed_by_enrolled_key() {
        let (signing, verifying) = SigningKey::generate().unwrap();
        let payload = br#"{"version":1,"entries":[]}"#;
        let signature = signing.sign_with_context(payload, THREAT_FEED_CONTEXT).unwrap();

        verify_signed_threat_feed(payload, &signature, &verifying.to_bytes()).unwrap();
    }

    #[test]
    fn rejects_tampered_payload() {
        let (signing, verifying) = SigningKey::generate().unwrap();
        let payload = br#"{"version":1,"entries":[]}"#;
        let signature = signing.sign_with_context(payload, THREAT_FEED_CONTEXT).unwrap();

        assert_eq!(
            verify_signed_threat_feed(br#"{"version":1,"entries":[1]}"#, &signature, &verifying.to_bytes()),
            Err(SlhDsaError::SignatureRejected)
        );
    }

    #[test]
    fn rejects_signature_from_unenrolled_key() {
        let (signing, _) = SigningKey::generate().unwrap();
        let (_, different_trust_key) = SigningKey::generate().unwrap();
        let payload = b"feed bytes are signed exactly as received";
        let signature = signing.sign_with_context(payload, THREAT_FEED_CONTEXT).unwrap();

        assert_eq!(
            verify_signed_threat_feed(payload, &signature, &different_trust_key.to_bytes()),
            Err(SlhDsaError::SignatureRejected)
        );
    }

    #[test]
    fn rejects_wrong_signature_context() {
        let (signing, verifying) = SigningKey::generate().unwrap();
        let payload = b"feed";
        let signature = signing.sign_with_context(payload, b"kaspa-wallet/other/v1").unwrap();

        assert_eq!(
            verify_signed_threat_feed(payload, &signature, &verifying.to_bytes()),
            Err(SlhDsaError::SignatureRejected)
        );
    }
}
