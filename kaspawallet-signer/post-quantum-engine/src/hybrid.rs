//! Detached post-quantum authorization for future wallet policies.
//! Does not alter Kaspa consensus transaction encoding or signatures.
use crate::{hash::shake256_domain, slh_dsa::{SigningKey, SlhDsaError, VerifyingKey}};

const AUTH_CONTEXT: &[u8] = b"kaspa-wallet/hybrid-transaction-authorization/v1";
const MAX_POLICY: usize = 64;
const MAX_NETWORK: usize = 32;

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct HybridAuthorizationProof {
    pub version: u16,
    pub network_id: Vec<u8>,
    pub policy_id: Vec<u8>,
    pub transaction_id: [u8; 32],
    pub public_key: [u8; 64],
    pub signature: Vec<u8>,
}

#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub enum HybridAuthorizationError { InvalidNetwork, InvalidPolicy, InvalidSignature, HashInput }
impl core::fmt::Display for HybridAuthorizationError {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        f.write_str(match self {
            Self::InvalidNetwork => "invalid network identifier",
            Self::InvalidPolicy => "invalid policy identifier",
            Self::InvalidSignature => "post-quantum authorization rejected",
            Self::HashInput => "authorization message encoding failed",
        })
    }
}
impl std::error::Error for HybridAuthorizationError {}

/// Sign the canonical 32-byte consensus txid. Caller must separately require
/// and validate the normal Kaspa consensus signature.
pub fn authorize_transaction(
    key: &SigningKey, network: &[u8], policy: &[u8], txid: [u8; 32],
) -> Result<HybridAuthorizationProof, HybridAuthorizationError> {
    validate(network, policy)?;
    let public_key = key.verifying_key().to_bytes();
    let fingerprint = shake256_domain(b"hybrid/key-fingerprint/v1", &[&public_key])
        .map_err(|_| HybridAuthorizationError::HashInput)?;
    let message = authorization_message(network, policy, &txid, &fingerprint)?;
    let signature = key.sign_with_context(&message, AUTH_CONTEXT)
        .map_err(|_: SlhDsaError| HybridAuthorizationError::InvalidSignature)?;
    Ok(HybridAuthorizationProof { version: 1, network_id: network.to_vec(),
        policy_id: policy.to_vec(), transaction_id: txid, public_key, signature })
}

/// Verify the PQ half. This function does not validate Kaspa consensus
/// signatures and must never be used alone as permission to broadcast.
pub fn verify_pq_authorization(
    proof: &HybridAuthorizationProof,
    enrolled_key: &VerifyingKey,
) -> Result<(), HybridAuthorizationError> {
    if proof.version != 1 { return Err(HybridAuthorizationError::InvalidSignature); }
    validate(&proof.network_id, &proof.policy_id)?;
    let embedded_key = VerifyingKey::from_bytes(proof.public_key)
        .map_err(|_| HybridAuthorizationError::InvalidSignature)?;
    if &embedded_key != enrolled_key {
        return Err(HybridAuthorizationError::InvalidSignature);
    }
    let public = enrolled_key;
    let fingerprint = shake256_domain(b"hybrid/key-fingerprint/v1", &[&proof.public_key])
        .map_err(|_| HybridAuthorizationError::HashInput)?;
    let message = authorization_message(&proof.network_id, &proof.policy_id, &proof.transaction_id, &fingerprint)?;
    public.verify_with_context(&message, &proof.signature, AUTH_CONTEXT)
        .map_err(|_| HybridAuthorizationError::InvalidSignature)
}

fn validate(network: &[u8], policy: &[u8]) -> Result<(), HybridAuthorizationError> {
    if network.is_empty() || network.len() > MAX_NETWORK { return Err(HybridAuthorizationError::InvalidNetwork); }
    if policy.is_empty() || policy.len() > MAX_POLICY { return Err(HybridAuthorizationError::InvalidPolicy); }
    Ok(())
}
fn authorization_message(
    network: &[u8], policy: &[u8], txid: &[u8; 32], fingerprint: &[u8; 32],
) -> Result<Vec<u8>, HybridAuthorizationError> {
    Ok(shake256_domain(AUTH_CONTEXT, &[network, policy, txid, fingerprint])
        .map_err(|_| HybridAuthorizationError::HashInput)?.to_vec())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn proof_binds_network_policy_txid_and_key() {
        let (key, _) = SigningKey::generate().unwrap();
        let proof = authorize_transaction(&key, b"kaspa-mainnet", b"policy-v1", [7; 32]).unwrap();
        verify_pq_authorization(&proof, &key.verifying_key()).unwrap();
        let mut altered = proof.clone();
        altered.network_id = b"kaspa-testnet-10".to_vec();
        assert_eq!(verify_pq_authorization(&altered, &key.verifying_key()), Err(HybridAuthorizationError::InvalidSignature));
        let mut altered = proof.clone();
        altered.policy_id = b"policy-v2".to_vec();
        assert_eq!(verify_pq_authorization(&altered, &key.verifying_key()), Err(HybridAuthorizationError::InvalidSignature));
        let mut altered = proof;
        altered.transaction_id[0] ^= 1;
        assert_eq!(verify_pq_authorization(&altered, &key.verifying_key()), Err(HybridAuthorizationError::InvalidSignature));
    }
}
