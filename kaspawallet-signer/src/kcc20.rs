//! KCC-20 fungible-token transition primitives (KCC-1/KCC-2/KCC-20).
//!
//! This module implements the language-independent KCC ABI. Callers must still
//! authenticate the exact covenant program, template, UTXO and KIP-20 binding
//! before a transaction can be signed or submitted.

use blake3::Hasher;

pub const TRANSFER_TAG: [u8; 4] = [0x79, 0xc7, 0x1c, 0x23];
pub const DELEGATOR_TAG: [u8; 4] = [0xfd, 0x3e, 0xf1, 0x4a];
pub const DEFAULT_MAX_TOKEN_INPUTS: usize = 3;
pub const DEFAULT_MAX_TOKEN_OUTPUTS: usize = 3;
pub const MAX_AMOUNT: u64 = i64::MAX as u64;

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Kcc20State {
    pub amount: u64,
    pub owner: [u8; 32],
    pub owner_scheme: u8,
    pub borrow_scheme: u8,
    pub borrow_guard: [u8; 32],
    pub extension_commitment: [u8; 32],
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Kcc20Error {
    InvalidInputCount,
    InvalidOutputCount,
    InvalidAmount,
    UnsupportedOwnerScheme(u8),
    UnsupportedBorrowScheme(u8),
    ExtensionMismatch,
    AmountNotConserved,
    InvalidWitness,
    BorrowDisabled,
    BorrowThresholdNotExceeded,
    BorrowedStateChanged,
    BorrowGuardMismatch,
    BorrowedOutputKasReduced,
    InvalidHashChain,
    EncodingOverflow,
}

pub type Result<T> = std::result::Result<T, Kcc20Error>;

fn push_explicit(out: &mut Vec<u8>, value: &[u8]) -> Result<()> {
    if value.len() > 75 { return Err(Kcc20Error::EncodingOverflow); }
    out.push(value.len() as u8);
    out.extend_from_slice(value);
    Ok(())
}

/// KCC-20 amount payload: non-negative signed-magnitude LE64, capped at i64::MAX.
pub fn encode_amount(amount: u64) -> Result<[u8; 8]> {
    if amount > MAX_AMOUNT { return Err(Kcc20Error::InvalidAmount); }
    Ok(amount.to_le_bytes())
}

pub fn validate_state(state: &Kcc20State) -> Result<()> {
    if state.amount > MAX_AMOUNT { return Err(Kcc20Error::InvalidAmount); }
    if state.owner_scheme > 0x04 {
        return Err(Kcc20Error::UnsupportedOwnerScheme(state.owner_scheme));
    }
    if state.borrow_scheme > 0x03 {
        return Err(Kcc20Error::UnsupportedBorrowScheme(state.borrow_scheme));
    }
    Ok(())
}

/// Canonical 112-byte KCC-20 state encoding from KCC-20 §1 and KCC-1 PushExplicit.
pub fn encode_state(state: &Kcc20State) -> Result<Vec<u8>> {
    validate_state(state)?;
    let amount = encode_amount(state.amount)?;
    let mut out = Vec::with_capacity(112);
    push_explicit(&mut out, &amount)?;
    push_explicit(&mut out, &state.owner)?;
    push_explicit(&mut out, &[state.owner_scheme])?;
    push_explicit(&mut out, &[state.borrow_scheme])?;
    push_explicit(&mut out, &state.borrow_guard)?;
    push_explicit(&mut out, &state.extension_commitment)?;
    Ok(out)
}

fn validate_family_counts(inputs: usize, outputs: usize, max_inputs: usize, max_outputs: usize) -> Result<()> {
    if inputs == 0 || inputs > max_inputs || inputs > DEFAULT_MAX_TOKEN_INPUTS {
        return Err(Kcc20Error::InvalidInputCount);
    }
    if outputs > max_outputs || outputs > DEFAULT_MAX_TOKEN_OUTPUTS {
        return Err(Kcc20Error::InvalidOutputCount);
    }
    Ok(())
}

/// Leader-side normal transfer checks. Signature authorization and covenant
/// execution must also succeed in the actual Kaspa consensus transaction.
pub fn validate_normal_transition(
    inputs: &[Kcc20State],
    outputs: &[Kcc20State],
    max_inputs: usize,
    max_outputs: usize,
) -> Result<()> {
    validate_family_counts(inputs.len(), outputs.len(), max_inputs, max_outputs)?;
    for state in inputs.iter().chain(outputs.iter()) { validate_state(state)?; }
    let commitment = inputs[0].extension_commitment;
    if inputs.iter().chain(outputs.iter()).any(|s| s.extension_commitment != commitment) {
        return Err(Kcc20Error::ExtensionMismatch);
    }
    let input_total = inputs.iter().try_fold(0u64, |sum, s| sum.checked_add(s.amount))
        .ok_or(Kcc20Error::InvalidAmount)?;
    let output_total = outputs.iter().try_fold(0u64, |sum, s| sum.checked_add(s.amount))
        .ok_or(Kcc20Error::InvalidAmount)?;
    if input_total != output_total { return Err(Kcc20Error::AmountNotConserved); }
    Ok(())
}

fn effective_threshold(guard: &[u8; 32]) -> u64 {
    let mut raw: [u8; 8] = guard[..8].try_into().expect("fixed eight-byte slice");
    let negative = raw[7] & 0x80 != 0;
    raw[7] &= 0x7f;
    if negative { 0 } else { u64::from_le_bytes(raw) }
}

/// Borrowed-receive state checks from KCC-20 §5. The caller must additionally
/// verify the 65-byte transaction signature with the selected Schnorr key and
/// the transaction's actual Kaspa sighash before signing/broadcast.
pub fn validate_borrowed_receive(
    leader: &Kcc20State,
    successor: &Kcc20State,
    witness: &[u8],
    successor_kas: u64,
    leader_input_kas: u64,
) -> Result<()> {
    validate_state(leader)?;
    validate_state(successor)?;
    if witness.first() != Some(&0x01) { return Err(Kcc20Error::InvalidWitness); }
    if successor.owner != leader.owner
        || successor.owner_scheme != leader.owner_scheme
        || successor.borrow_scheme != leader.borrow_scheme
        || successor.extension_commitment != leader.extension_commitment
    {
        return Err(Kcc20Error::BorrowedStateChanged);
    }
    if successor_kas < leader_input_kas { return Err(Kcc20Error::BorrowedOutputKasReduced); }
    let delta = successor.amount.checked_sub(leader.amount)
        .ok_or(Kcc20Error::BorrowThresholdNotExceeded)?;
    if delta == 0 { return Err(Kcc20Error::BorrowThresholdNotExceeded); }

    match leader.borrow_scheme {
        0x00 => return Err(Kcc20Error::BorrowDisabled),
        0x01 => {
            if witness.len() != 1 { return Err(Kcc20Error::InvalidWitness); }
            if delta <= effective_threshold(&leader.borrow_guard) {
                return Err(Kcc20Error::BorrowThresholdNotExceeded);
            }
            if successor.borrow_guard != leader.borrow_guard {
                return Err(Kcc20Error::BorrowGuardMismatch);
            }
        }
        0x02 => {
            if witness.len() != 66 { return Err(Kcc20Error::InvalidWitness); }
            if successor.borrow_guard != leader.borrow_guard {
                return Err(Kcc20Error::BorrowGuardMismatch);
            }
        }
        0x03 => {
            if witness.len() != 130 { return Err(Kcc20Error::InvalidWitness); }
            let next_guard: [u8; 32] = witness[1..33].try_into().map_err(|_| Kcc20Error::InvalidWitness)?;
            let one_time_pubkey: [u8; 32] = witness[33..65].try_into().map_err(|_| Kcc20Error::InvalidWitness)?;
            let mut hasher = Hasher::new();
            hasher.update(&next_guard);
            hasher.update(&one_time_pubkey);
            if hasher.finalize().as_bytes() != &leader.borrow_guard {
                return Err(Kcc20Error::InvalidHashChain);
            }
            if successor.borrow_guard != next_guard { return Err(Kcc20Error::BorrowGuardMismatch); }
        }
        other => return Err(Kcc20Error::UnsupportedBorrowScheme(other)),
    }
    Ok(())
}

/// KCC-1 canonical minimal data push.
pub fn push_minimal(out: &mut Vec<u8>, value: &[u8]) -> Result<()> {
    if value.is_empty() {
        out.push(0x00);
    } else if value.len() == 1 && (1..=16).contains(&value[0]) {
        out.push(0x50 + value[0]);
    } else if value.len() == 1 && value[0] == 0x81 {
        out.push(0x4f);
    } else if value.len() <= 75 {
        out.push(value.len() as u8);
        out.extend_from_slice(value);
    } else if value.len() <= 255 {
        out.extend_from_slice(&[0x4c, value.len() as u8]);
        out.extend_from_slice(value);
    } else if value.len() <= 65535 {
        out.push(0x4d);
        out.extend_from_slice(&(value.len() as u16).to_le_bytes());
        out.extend_from_slice(value);
    } else {
        return Err(Kcc20Error::EncodingOverflow);
    }
    Ok(())
}

/// KCC-20 transfer(next_states,witness) argument pushes, followed by OP_DATA_4
/// and the finalized transfer dispatch tag. The redeem program is appended by
/// the transaction assembly layer as the final PushMinimal element.
pub fn encode_transfer_arguments(next_states: &[Kcc20State], witness: &[u8]) -> Result<Vec<u8>> {
    if next_states.is_empty() || next_states.len() > DEFAULT_MAX_TOKEN_OUTPUTS {
        return Err(Kcc20Error::InvalidOutputCount);
    }
    for state in next_states { validate_state(state)?; }
    let mut amounts = Vec::with_capacity(next_states.len() * 8);
    let mut owners = Vec::with_capacity(next_states.len() * 32);
    let mut owner_schemes = Vec::with_capacity(next_states.len());
    let mut borrow_schemes = Vec::with_capacity(next_states.len());
    let mut borrow_guards = Vec::with_capacity(next_states.len() * 32);
    let mut commitments = Vec::with_capacity(next_states.len() * 32);
    for state in next_states {
        amounts.extend_from_slice(&encode_amount(state.amount)?);
        owners.extend_from_slice(&state.owner);
        owner_schemes.push(state.owner_scheme);
        borrow_schemes.push(state.borrow_scheme);
        borrow_guards.extend_from_slice(&state.borrow_guard);
        commitments.extend_from_slice(&state.extension_commitment);
    }
    let mut out = Vec::new();
    for field in [&amounts[..], &owners[..], &owner_schemes[..], &borrow_schemes[..],
                  &borrow_guards[..], &commitments[..], witness] {
        push_minimal(&mut out, field)?;
    }
    out.push(0x04);
    out.extend_from_slice(&TRANSFER_TAG);
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn state(amount: u64, owner_byte: u8) -> Kcc20State {
        Kcc20State {
            amount, owner: [owner_byte; 32], owner_scheme: 0, borrow_scheme: 0,
            borrow_guard: [0; 32], extension_commitment: [0; 32],
        }
    }

    #[test]
    fn state_encoding_matches_final_kcc20_vector_length_and_fields() {
        let s = Kcc20State {
            amount: 1000, owner: [0x11; 32], owner_scheme: 1, borrow_scheme: 1,
            borrow_guard: [0; 32], extension_commitment: [0; 32],
        };
        let encoded = encode_state(&s).unwrap();
        assert_eq!(encoded.len(), 112);
        assert_eq!(&encoded[..9], &[8, 0xe8, 3, 0, 0, 0, 0, 0, 0]);
        assert_eq!(encoded[9], 32);
        assert_eq!(&encoded[10..42], &[0x11; 32]);
        assert_eq!(&encoded[42..46], &[1, 1, 32, 0]);
    }

    #[test]
    fn normal_transfer_conserves_amount_and_extension_commitment() {
        let inputs = [state(1000, 1)];
        let outputs = [state(600, 2), state(400, 3)];
        assert_eq!(validate_normal_transition(&inputs, &outputs, 3, 3), Ok(()));
    }

    #[test]
    fn normal_transfer_rejects_supply_creation() {
        let inputs = [state(1000, 1)];
        let outputs = [state(1001, 2)];
        assert_eq!(validate_normal_transition(&inputs, &outputs, 3, 3), Err(Kcc20Error::AmountNotConserved));
    }

    #[test]
    fn transfer_arguments_end_with_official_dispatch_tag() {
        let encoded = encode_transfer_arguments(&[state(600, 2)], &[0]).unwrap();
        assert!(encoded.ends_with(&[0x04, 0x79, 0xc7, 0x1c, 0x23]));
    }

    #[test]
    fn rejects_unassigned_owner_and_borrow_schemes() {
        let mut s = state(1, 1);
        s.owner_scheme = 5;
        assert_eq!(validate_state(&s), Err(Kcc20Error::UnsupportedOwnerScheme(5)));
        s.owner_scheme = 0;
        s.borrow_scheme = 4;
        assert_eq!(validate_state(&s), Err(Kcc20Error::UnsupportedBorrowScheme(4)));
    }
}


/// Verify a KCC-20 65-byte Schnorr witness against the exact Rusty-Kaspa
/// transaction sighash. The supplied transaction MUST contain the complete,
/// correctly ordered UTXO entries for every input (including covenant IDs).
/// This verifies cryptographic authorization only; covenant VM execution and
/// token state-transition checks remain separate mandatory validation steps.
pub fn verify_kcc20_sighash_all(
    transaction: &impl kaspa_consensus_core::tx::VerifiableTransaction,
    input_index: usize,
    x_only_public_key: &[u8; 32],
    signature_with_hash_type: &[u8],
) -> Result<(), Kcc20Error> {
    use kaspa_consensus_core::hashing::{
        sighash::{calc_schnorr_signature_hash, SigHashReusedValuesUnsync},
        sighash_type::SIG_HASH_ALL,
    };
    use secp256k1::{schnorr::Signature, Message, XOnlyPublicKey};

    if signature_with_hash_type.len() != 65 || signature_with_hash_type[64] != 0x01 {
        return Err(Kcc20Error::InvalidWitness);
    }
    if input_index >= transaction.inputs().len() || transaction.utxo(input_index).is_none() {
        return Err(Kcc20Error::InvalidWitness);
    }
    let public_key = XOnlyPublicKey::from_slice(x_only_public_key)
        .map_err(|_| Kcc20Error::InvalidWitness)?;
    let signature = Signature::from_slice(&signature_with_hash_type[..64])
        .map_err(|_| Kcc20Error::InvalidWitness)?;
    let reused = SigHashReusedValuesUnsync::new();
    let digest = calc_schnorr_signature_hash(transaction, input_index, SIG_HASH_ALL, &reused);
    let message = Message::from_digest_slice(digest.as_bytes())
        .map_err(|_| Kcc20Error::InvalidWitness)?;
    signature.verify(&message, &public_key)
        .map_err(|_| Kcc20Error::InvalidWitness)
}
