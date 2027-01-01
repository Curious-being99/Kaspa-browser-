//! Domain-separated digest functions.
//!
//! Inputs are framed with explicit lengths. This prevents ambiguous
//! concatenations and prevents the same bytes being interpreted in two
//! different protocol domains.

use sha2::{Digest, Sha512};
use sha3::{
    Shake256,
    digest::{ExtendableOutput, Update, XofReader},
};

const PREFIX: &[u8] = b"KASPA-POST-QUANTUM-ENGINE\\0";

/// Compute a 256-bit SHAKE256 digest with an explicit protocol domain.
///
/// Each part is length-prefixed with an unsigned 64-bit big-endian length.
/// The domain is length-prefixed with an unsigned 32-bit big-endian length.
pub fn shake256_domain(domain: &[u8], parts: &[&[u8]]) -> Result<[u8; 32], HashInputError> {
    let domain_len = u32::try_from(domain.len()).map_err(|_| HashInputError::DomainTooLong)?;
    let mut state = Shake256::default();
    Update::update(&mut state, PREFIX);
    Update::update(&mut state, &domain_len.to_be_bytes());
    Update::update(&mut state, domain);

    for part in parts {
        let len = u64::try_from(part.len()).map_err(|_| HashInputError::PartTooLong)?;
        Update::update(&mut state, &len.to_be_bytes());
        Update::update(&mut state, part);
    }

    let mut reader = state.finalize_xof();
    let mut output = [0u8; 32];
    reader.read(&mut output);
    Ok(output)
}

/// Compute a 512-bit SHA-512 digest with the same unambiguous framing.
pub fn sha512_domain(domain: &[u8], parts: &[&[u8]]) -> Result<[u8; 64], HashInputError> {
    let domain_len = u32::try_from(domain.len()).map_err(|_| HashInputError::DomainTooLong)?;
    let mut state = Sha512::new();
    Digest::update(&mut state, PREFIX);
    Digest::update(&mut state, domain_len.to_be_bytes());
    Digest::update(&mut state, domain);

    for part in parts {
        let len = u64::try_from(part.len()).map_err(|_| HashInputError::PartTooLong)?;
        Digest::update(&mut state, len.to_be_bytes());
        Digest::update(&mut state, part);
    }

    Ok(state.finalize().into())
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum HashInputError {
    DomainTooLong,
    PartTooLong,
}

impl core::fmt::Display for HashInputError {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        match self {
            Self::DomainTooLong => f.write_str("cryptographic domain exceeds u32 length"),
            Self::PartTooLong => f.write_str("hash input part exceeds u64 length"),
        }
    }
}

impl std::error::Error for HashInputError {}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn domains_are_separated() {
        assert_ne!(
            shake256_domain(b"wallet/tx", &[b"payload"]).unwrap(),
            shake256_domain(b"wallet/message", &[b"payload"]).unwrap()
        );
    }

    #[test]
    fn framing_prevents_ambiguous_concatenation() {
        assert_ne!(
            shake256_domain(b"test", &[b"ab", b"c"]).unwrap(),
            shake256_domain(b"test", &[b"a", b"bc"]).unwrap()
        );
    }

    #[test]
    fn sha512_domain_returns_512_bits() {
        assert_eq!(sha512_domain(b"test", &[b"data"]).unwrap().len(), 64);
    }
}
