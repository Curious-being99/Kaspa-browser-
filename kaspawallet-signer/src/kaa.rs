//! Native ECDSA key primitives for KAA rotating hashed-key controllers.
//!
//! KAA is a draft and intentionally leaves controller proof encoding and the
//! signed message to the selected controller policy. This module therefore
//! provides only the cryptographic primitive: fresh secp256k1 keys, the KCC-2
//! BLAKE3 public-key commitment, and ECDSA signing/verification of a caller-
//! supplied 32-byte digest. It does not construct or approve a KAA transaction.

use zeroize::{Zeroize, ZeroizeOnDrop, Zeroizing};

/// A fresh ECDSA controller key. Secret material never has a public accessor.
#[derive(Zeroize, ZeroizeOnDrop)]
pub struct KaaEcdsaKey {
    secret: [u8; 32],
}

impl KaaEcdsaKey {
    /// Generate a fresh secp256k1 private key using the operating-system CSPRNG.
    pub fn generate() -> Result<Self, String> {
        use secp256k1::SecretKey;
        for _ in 0..128 {
            let mut candidate = Zeroizing::new([0u8; 32]);
            getrandom::getrandom(candidate.as_mut())
                .map_err(|_| "OS CSPRNG unavailable for KAA key rotation".to_string())?;
            if SecretKey::from_slice(candidate.as_ref()).is_ok() {
                return Ok(Self { secret: *candidate });
            }
        }
        Err("Unable to generate a valid KAA secp256k1 key".into())
    }

    /// Return the canonical compressed 33-byte SEC1 public key.
    pub fn compressed_public_key(&self) -> Result<[u8; 33], String> {
        use secp256k1::SecretKey;
        let secret = SecretKey::from_slice(&self.secret)
            .map_err(|_| "KAA key material is invalid".to_string())?;
        Ok(secret.public_key(secp256k1::SECP256K1).serialize())
    }

    /// KCC-2 p2pkh-ecdsa/v1 authority commitment: unkeyed BLAKE3(pubkey).
    pub fn public_key_commitment(&self) -> Result<[u8; 32], String> {
        let public_key = self.compressed_public_key()?;
        Ok(*blake3::hash(&public_key).as_bytes())
    }

    /// Sign the controller-policy-defined 32-byte digest with ECDSA.
    /// The caller must use the exact digest prescribed by its controller ABI.
    pub fn sign_digest(&self, digest: [u8; 32]) -> Result<[u8; 64], String> {
        use secp256k1::{Message, SecretKey};
        let secret = SecretKey::from_slice(&self.secret)
            .map_err(|_| "KAA key material is invalid".to_string())?;
        let message = Message::from_digest_slice(&digest)
            .map_err(|_| "KAA signing digest must be exactly 32 bytes".to_string())?;
        Ok(secp256k1::SECP256K1.sign_ecdsa(&message, &secret).serialize_compact())
    }
}

/// Verify a KAA ECDSA proof against the currently committed compressed key.
pub fn verify_rotation_authorization(
    current_commitment: [u8; 32],
    compressed_public_key: [u8; 33],
    digest: [u8; 32],
    compact_signature: [u8; 64],
) -> Result<(), String> {
    use secp256k1::{ecdsa::Signature, Message, PublicKey};
    if *blake3::hash(&compressed_public_key).as_bytes() != current_commitment {
        return Err("KAA revealed ECDSA public key does not match current controller commitment".into());
    }
    let public_key = PublicKey::from_slice(&compressed_public_key)
        .map_err(|_| "KAA ECDSA public key is not a valid compressed secp256k1 key".to_string())?;
    let signature = Signature::from_compact(&compact_signature)
        .map_err(|_| "KAA ECDSA signature encoding is invalid".to_string())?;
    let message = Message::from_digest_slice(&digest)
        .map_err(|_| "KAA signing digest must be exactly 32 bytes".to_string())?;
    secp256k1::SECP256K1.verify_ecdsa(&message, &signature, &public_key)
        .map_err(|_| "KAA ECDSA transaction authorization failed".into())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rotating_ecdsa_key_commitment_and_signature_round_trip() {
        let current = KaaEcdsaKey::generate().unwrap();
        let next = KaaEcdsaKey::generate().unwrap();
        let current_commitment = current.public_key_commitment().unwrap();
        let next_commitment = next.public_key_commitment().unwrap();
        assert_ne!(current_commitment, next_commitment);

        let public_key = current.compressed_public_key().unwrap();
        let digest = [0x42; 32];
        let signature = current.sign_digest(digest).unwrap();
        verify_rotation_authorization(current_commitment, public_key, digest, signature).unwrap();
        assert!(verify_rotation_authorization(next_commitment, public_key, digest, signature).is_err());
        assert!(verify_rotation_authorization(current_commitment, public_key, [0x43; 32], signature).is_err());
    }
}
