//! FIPS 205 stateless hash-based signatures.
//!
//! SLH-DSA-SHAKE-256f is the fast Category 5 parameter set. FIPS 205 already
//! composes FORS and WOTS+ internally; this module intentionally delegates
//! those standardized constructions to the implementation instead of
//! reimplementing cryptographic primitives locally.

use fips205::{
    slh_dsa_shake_256f,
    traits::{KeyGen, SerDes, Signer, Verifier},
};

/// FIPS 205 public-key length for SLH-DSA-SHAKE-256f.
pub const PUBLIC_KEY_LEN: usize = slh_dsa_shake_256f::PK_LEN;
/// FIPS 205 signature length for SLH-DSA-SHAKE-256f.
pub const SIGNATURE_LEN: usize = slh_dsa_shake_256f::SIG_LEN;

/// Fixed context for this wallet engine. Do not reuse this key/context pair
/// for a different protocol or message purpose.
pub const SIGNING_CONTEXT: &[u8] = b"kaspa-wallet/post-quantum/v1";

#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub enum SlhDsaError {
    RandomnessUnavailable,
    InvalidPublicKey,
    InvalidSignatureLength,
    SignatureRejected,
    ContextTooLong,
    InvalidPrivateKey,
}

impl core::fmt::Display for SlhDsaError {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        match self {
            Self::RandomnessUnavailable => f.write_str("operating-system cryptographic randomness unavailable"),
            Self::InvalidPublicKey => f.write_str("invalid SLH-DSA public key encoding"),
            Self::InvalidSignatureLength => f.write_str("invalid SLH-DSA-SHAKE-256f signature length"),
            Self::SignatureRejected => f.write_str("SLH-DSA signature verification failed"),
            Self::ContextTooLong => f.write_str("SLH-DSA context exceeds 255 bytes"),
            Self::InvalidPrivateKey => f.write_str("invalid SLH-DSA private key encoding"),
        }
    }
}

impl std::error::Error for SlhDsaError {}

/// Secret signing key. The underlying FIPS 205 implementation zeroizes its
/// secret-key material on drop.
pub struct SigningKey {
    inner: slh_dsa_shake_256f::PrivateKey,
}

impl SigningKey {
    /// Generate a fresh keypair using the implementation's OS-backed CSPRNG.
    pub fn generate() -> Result<(Self, VerifyingKey), SlhDsaError> {
        let (public, secret) = slh_dsa_shake_256f::try_keygen()
            .map_err(|_| SlhDsaError::RandomnessUnavailable)?;
        let public_bytes = public.into_bytes();
        Ok((
            Self { inner: secret },
            VerifyingKey { bytes: public_bytes },
        ))
    }

    /// Sign the exact message bytes using hedged FIPS 205 signing.
    pub fn sign(&self, message: &[u8]) -> Result<Vec<u8>, SlhDsaError> {
        self.sign_with_context(message, SIGNING_CONTEXT)
    }

    /// Sign bytes with an explicit protocol context. Contexts are limited to
    /// 255 bytes by FIPS 205. Prefer a dedicated constant for each protocol.
    /// Return the corresponding public verification key.
    pub fn verifying_key(&self) -> VerifyingKey {
        VerifyingKey { bytes: self.inner.get_public_key().into_bytes() }
    }

    /// Export the canonical 128-byte FIPS 205 private-key encoding.
    /// Callers must encrypt it immediately and zeroize all temporary copies.
    pub fn export_private_key(&self) -> [u8; slh_dsa_shake_256f::SK_LEN] {
        self.inner.clone().into_bytes()
    }

    /// Restore and integrity-check the canonical private-key encoding.
    pub fn import_private_key(
        bytes: [u8; slh_dsa_shake_256f::SK_LEN],
    ) -> Result<(Self, VerifyingKey), SlhDsaError> {
        let inner = slh_dsa_shake_256f::PrivateKey::try_from_bytes(bytes)
            .map_err(|_| SlhDsaError::InvalidPrivateKey)?;
        let verifying = VerifyingKey { bytes: inner.get_public_key().into_bytes() };
        Ok((Self { inner }, verifying))
    }

    pub fn sign_with_context(
        &self,
        message: &[u8],
        context: &[u8],
    ) -> Result<Vec<u8>, SlhDsaError> {
        if context.len() > 255 {
            return Err(SlhDsaError::ContextTooLong);
        }
        let signature = self
            .inner
            .try_sign(message, context, true)
            .map_err(|_| SlhDsaError::RandomnessUnavailable)?;
        Ok(signature.to_vec())
    }
}

/// Public verification key for SLH-DSA-SHAKE-256f.
#[derive(Clone, Eq, PartialEq)]
pub struct VerifyingKey {
    bytes: [u8; PUBLIC_KEY_LEN],
}

impl VerifyingKey {
    /// Parse a public key from its canonical FIPS 205 byte encoding.
    pub fn from_bytes(bytes: [u8; PUBLIC_KEY_LEN]) -> Result<Self, SlhDsaError> {
        slh_dsa_shake_256f::PublicKey::try_from_bytes(bytes)
            .map_err(|_| SlhDsaError::InvalidPublicKey)?;
        Ok(Self { bytes })
    }

    /// Return the canonical public-key encoding.
    pub fn to_bytes(&self) -> [u8; PUBLIC_KEY_LEN] {
        self.bytes
    }

    /// Verify a signature. Rejects all non-canonical lengths before parsing.
    pub fn verify(&self, message: &[u8], signature: &[u8]) -> Result<(), SlhDsaError> {
        self.verify_with_context(message, signature, SIGNING_CONTEXT)
    }

    /// Verify using the explicit FIPS 205 context associated with the protocol.
    pub fn verify_with_context(
        &self, message: &[u8], signature: &[u8], context: &[u8],
    ) -> Result<(), SlhDsaError> {
        if context.len() > 255 { return Err(SlhDsaError::ContextTooLong); }
        let signature: &[u8; SIGNATURE_LEN] = signature
            .try_into()
            .map_err(|_| SlhDsaError::InvalidSignatureLength)?;
        let public = slh_dsa_shake_256f::PublicKey::try_from_bytes(self.bytes)
            .map_err(|_| SlhDsaError::InvalidPublicKey)?;
        if public.verify(message, signature, context) { Ok(()) }
        else { Err(SlhDsaError::SignatureRejected) }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn keygen_sign_verify_and_tamper_rejection() {
        let (signing, verifying) = SigningKey::generate().expect("OS CSPRNG must be available");
        let message = b"wallet authorization test vector";
        let signature = signing.sign(message).expect("signing must succeed");

        assert_eq!(signature.len(), SIGNATURE_LEN);
        verifying.verify(message, &signature).expect("signature must verify");
        assert_eq!(
            verifying.verify(b"tampered authorization", &signature),
            Err(SlhDsaError::SignatureRejected)
        );
    }

    #[test]
    fn malformed_signature_length_is_rejected() {
        let (_, verifying) = SigningKey::generate().expect("OS CSPRNG must be available");
        assert_eq!(
            verifying.verify(b"message", &[0u8; 32]),
            Err(SlhDsaError::InvalidSignatureLength)
        );
    }

    #[test]
    fn public_key_round_trips() {
        let (_, verifying) = SigningKey::generate().expect("OS CSPRNG must be available");
        let restored = VerifyingKey::from_bytes(verifying.to_bytes()).unwrap();
        assert_eq!(restored, verifying);
    }
}
