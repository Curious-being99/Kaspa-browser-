//! KCC-20 fungible-token transition primitives (KCC-1/KCC-2/KCC-20).
//!
//! This module implements the language-independent KCC ABI. Callers must still
//! authenticate the exact covenant program, template, UTXO and KIP-20 binding
//! before a transaction can be signed or submitted.

use blake3::Hasher;
use std::io::Read;
use base64::Engine as _;
use kaspa_consensus_core::tx::{VerifiableTransaction, TransactionOutput, CovenantBinding, ScriptPublicKey, Transaction, TransactionInput, TransactionOutpoint};
use kaspa_consensus_core::subnets::SUBNETWORK_ID_NATIVE;
use kaspa_consensus_core::hashing::sighash::SigHashReusedValuesUnsync;
use kaspa_txscript::{caches::Cache, covenants::CovenantsContext, EngineCtx, EngineFlags, TxScriptEngine};
use kaspa_consensus_core::utxo::utxo_entry::UtxoEntry;
use kaspa_hashes::Hash;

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
    UnsupportedExtensionCommitment,
    BorrowThresholdNotExceeded,
    BorrowedStateChanged,
    BorrowGuardMismatch,
    BorrowedOutputKasReduced,
    InvalidHashChain,
    EncodingOverflow,
    InvalidProgram,
    InvalidCovenantBinding,
    InvalidCellAddress,
    InvalidStorageMass,
    ArtifactAuthenticationFailed,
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
    // Match the canonical KIP-20 state ABI used by the Android protocol
    // codec and the 145-byte reference-program state:
    // amount, owner, owner_scheme, borrow_scheme, borrow_guard, extension.
    push_explicit(&mut out, &[state.borrow_scheme])?;
    push_explicit(&mut out, &state.borrow_guard)?;
    push_explicit(&mut out, &state.extension_commitment)?;
    Ok(out)
}

/// Decode the canonical 112-byte KCC-20 state using strict PushExplicit lengths.
/// Rejects truncated, overlong, or non-canonical encodings before any state is
/// used for UTXO selection, transaction construction, or signing.
pub fn decode_state(encoded: &[u8]) -> Result<Kcc20State> {
    if encoded.len() != 112 {
        return Err(Kcc20Error::InvalidProgram);
    }
    let mut offset = 0usize;
    let mut take = |expected: usize| -> Result<&[u8]> {
        let length = *encoded.get(offset).ok_or(Kcc20Error::InvalidProgram)? as usize;
        offset += 1;
        if length != expected {
            return Err(Kcc20Error::InvalidProgram);
        }
        let end = offset.checked_add(length).ok_or(Kcc20Error::InvalidProgram)?;
        let value = encoded.get(offset..end).ok_or(Kcc20Error::InvalidProgram)?;
        offset = end;
        Ok(value)
    };

    let amount_bytes: [u8; 8] = take(8)?.try_into().map_err(|_| Kcc20Error::InvalidProgram)?;
    let owner: [u8; 32] = take(32)?.try_into().map_err(|_| Kcc20Error::InvalidProgram)?;
    let owner_scheme = take(1)?[0];
    let borrow_scheme = take(1)?[0];
    let borrow_guard: [u8; 32] = take(32)?.try_into().map_err(|_| Kcc20Error::InvalidProgram)?;
    let extension_commitment: [u8; 32] = take(32)?.try_into().map_err(|_| Kcc20Error::InvalidProgram)?;
    if offset != encoded.len() {
        return Err(Kcc20Error::InvalidProgram);
    }

    let state = Kcc20State {
        amount: u64::from_le_bytes(amount_bytes),
        owner,
        owner_scheme,
        borrow_scheme,
        borrow_guard,
        extension_commitment,
    };
    validate_state(&state)?;
    Ok(state)
}

/// Runtime program layout supplied by an authenticated KCC-1 deployment artifact.
/// No program length, state offset, template hash, or dispatch tag is selected by
/// this crate: callers must obtain this descriptor from verified deployment
/// metadata and bind its artifact digest to the node-verified covenant lineage.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Kcc20ProgramLayout {
    pub program_length: usize,
    pub state_offset: usize,
    pub state_length: usize,
    pub template_hash_offset: usize,
    pub template_hash: Vec<u8>,
    pub immutable_suffix_digest: Hash,
}

impl Kcc20ProgramLayout {
    pub fn validate(&self) -> Result<()> {
        let state_end = self.state_offset.checked_add(self.state_length)
            .ok_or(Kcc20Error::InvalidProgram)?;
        let hash_end = self.template_hash_offset.checked_add(self.template_hash.len())
            .ok_or(Kcc20Error::InvalidProgram)?;
        if self.program_length == 0
            || self.state_length == 0
            || state_end > self.program_length
            || self.template_hash.is_empty()
            || hash_end > self.program_length
            || (self.template_hash_offset < state_end && self.state_offset < hash_end)
            || self.immutable_suffix_digest == Hash::default()
        {
            return Err(Kcc20Error::InvalidProgram);
        }
        Ok(())
    }

    /// Check a program against authenticated, deployment-specific layout data.
    /// The immutable digest is calculated over the program after zeroing the
    /// mutable state region, so changing token balances/owners does not change
    /// the covenant family's code identity.
    pub fn verify_program(&self, program: &[u8]) -> Result<()> {
        self.validate()?;
        if program.len() != self.program_length {
            return Err(Kcc20Error::InvalidProgram);
        }
        let hash_end = self.template_hash_offset + self.template_hash.len();
        if program.get(self.template_hash_offset..hash_end) != Some(self.template_hash.as_slice()) {
            return Err(Kcc20Error::InvalidProgram);
        }
        let mut immutable = program.to_vec();
        immutable[self.state_offset..self.state_offset + self.state_length].fill(0);
        let digest = blake3::hash(&immutable);
        if digest.as_bytes() != &self.immutable_suffix_digest.as_bytes() {
            return Err(Kcc20Error::InvalidProgram);
        }
        Ok(())
    }
}

/// Authenticated deployment metadata decoded from the KCC-1 Program ABI.
/// The caller must authenticate artifact provenance and match covenant_id to
/// node-verified KIP-20 bindings before using this descriptor.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Kcc20Deployment {
    pub covenant_id: Hash,
    pub artifact_digest: Hash,
    pub transfer_tag: [u8; 4],
    pub delegator_tag: [u8; 4],
    pub max_token_inputs: usize,
    pub max_token_outputs: usize,
    pub supported_owner_schemes: Vec<u8>,
}

impl Kcc20Deployment {
    pub fn validate(&self) -> Result<()> {
        let zero = Hash::default();
        if self.covenant_id == zero
            || self.artifact_digest == zero
            || self.transfer_tag == [0u8; 4]
            || self.delegator_tag == [0u8; 4]
            || self.transfer_tag == self.delegator_tag
            || self.max_token_inputs == 0
            || self.max_token_outputs == 0
            || self.supported_owner_schemes.is_empty()
            || self.supported_owner_schemes.iter().any(|scheme| *scheme > 0x04)
        {
            return Err(Kcc20Error::InvalidProgram);
        }
        let mut schemes = self.supported_owner_schemes.clone();
        schemes.sort_unstable();
        schemes.dedup();
        if schemes.len() != self.supported_owner_schemes.len() {
            return Err(Kcc20Error::InvalidProgram);
        }
        Ok(())
    }

    /// Validate a complete covenant-family transition using only the limits and
    /// owner-scheme subset carried by the authenticated deployment descriptor.
    pub fn validate_transition(
        &self,
        inputs: &[Kcc20State],
        outputs: &[Kcc20State],
    ) -> Result<()> {
        self.validate()?;
        validate_family_counts(
            inputs.len(),
            outputs.len(),
            self.max_token_inputs,
            self.max_token_outputs,
        )?;
        for state in inputs.iter().chain(outputs.iter()) {
            self.validate_state(state)?;
        }
        let commitment = inputs.first()
            .ok_or(Kcc20Error::InvalidInputCount)?
            .extension_commitment;
        if inputs.iter().chain(outputs.iter())
            .any(|state| state.extension_commitment != commitment)
        {
            return Err(Kcc20Error::ExtensionMismatch);
        }
        let input_total = inputs.iter().try_fold(0u64, |sum, state| sum.checked_add(state.amount))
            .ok_or(Kcc20Error::InvalidAmount)?;
        let output_total = outputs.iter().try_fold(0u64, |sum, state| sum.checked_add(state.amount))
            .ok_or(Kcc20Error::InvalidAmount)?;
        if input_total != output_total {
            return Err(Kcc20Error::AmountNotConserved);
        }
        Ok(())
    }

    pub fn validate_state(&self, state: &Kcc20State) -> Result<()> {
        self.validate()?;
        validate_state(state)?;
        if !self.supported_owner_schemes.contains(&state.owner_scheme) {
            return Err(Kcc20Error::UnsupportedOwnerScheme(state.owner_scheme));
        }
        Ok(())
    }
}

fn validate_family_counts(inputs: usize, outputs: usize, max_inputs: usize, max_outputs: usize) -> Result<()> {
    if inputs == 0 || inputs > max_inputs {
        return Err(Kcc20Error::InvalidInputCount);
    }
    if outputs > max_outputs {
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
    // Normal owner-authorized transfers may carry any assigned borrow policy;
    // the owner can update it as part of the successor state. Extended state is
    // opaque to KCC-20, but its commitment is part of token identity and MUST
    // remain identical across every input and continuation output.
    let extension_commitment = inputs.first()
        .ok_or(Kcc20Error::InvalidInputCount)?
        .extension_commitment;
    if inputs.iter().chain(outputs.iter())
        .any(|state| state.extension_commitment != extension_commitment)
    {
        return Err(Kcc20Error::ExtensionMismatch);
    }
    let input_total = inputs.iter().try_fold(0u64, |sum, s| sum.checked_add(s.amount))
        .ok_or(Kcc20Error::InvalidAmount)?;
    let output_total = outputs.iter().try_fold(0u64, |sum, s| sum.checked_add(s.amount))
        .ok_or(Kcc20Error::InvalidAmount)?;
    if input_total != output_total { return Err(Kcc20Error::AmountNotConserved); }
    Ok(())
}

/// Validate the token-side accounting for a borrowed receive. The leader
/// successor is output zero and must retain the borrower's identity/policy.
/// The only permitted net token increase is the leader's borrowed delta;
/// every other token input/output is covered by aggregate conservation and
/// the covenant VM's per-output transition checks.
pub fn validate_borrowed_token_transition(
    inputs: &[Kcc20State],
    outputs: &[Kcc20State],
) -> Result<u64> {
    if inputs.is_empty() || inputs.len() > DEFAULT_MAX_TOKEN_INPUTS {
        return Err(Kcc20Error::InvalidInputCount);
    }
    if outputs.is_empty() || outputs.len() > DEFAULT_MAX_TOKEN_OUTPUTS {
        return Err(Kcc20Error::InvalidOutputCount);
    }
    for state in inputs.iter().chain(outputs.iter()) {
        validate_state(state)?;
    }
    let leader = &inputs[0];
    let successor = &outputs[0];
    if leader.borrow_scheme == 0 {
        return Err(Kcc20Error::BorrowDisabled);
    }
    if successor.owner != leader.owner
        || successor.owner_scheme != leader.owner_scheme
        || successor.borrow_scheme != leader.borrow_scheme
        || successor.extension_commitment != leader.extension_commitment
        || (leader.borrow_scheme != 0x03 && successor.borrow_guard != leader.borrow_guard)
    {
        return Err(Kcc20Error::BorrowedStateChanged);
    }
    if inputs.iter().chain(outputs.iter())
        .any(|state| state.extension_commitment != leader.extension_commitment)
    {
        return Err(Kcc20Error::ExtensionMismatch);
    }
    let delta = successor.amount.checked_sub(leader.amount)
        .filter(|delta| *delta > 0)
        .ok_or(Kcc20Error::BorrowThresholdNotExceeded)?;
    if leader.borrow_scheme == 0x01 && delta <= effective_threshold(&leader.borrow_guard) {
        return Err(Kcc20Error::BorrowThresholdNotExceeded);
    }
    let input_total = inputs.iter().try_fold(0u64, |sum, state| sum.checked_add(state.amount))
        .ok_or(Kcc20Error::InvalidAmount)?;
    let output_total = outputs.iter().try_fold(0u64, |sum, state| sum.checked_add(state.amount))
        .ok_or(Kcc20Error::InvalidAmount)?;
    if output_total.checked_sub(input_total) != Some(delta) {
        return Err(Kcc20Error::AmountNotConserved);
    }
    Ok(delta)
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
pub fn encode_transfer_arguments_for_deployment(
    next_states: &[Kcc20State],
    witness: &[u8],
    deployment: &Kcc20Deployment,
) -> Result<Vec<u8>> {
    deployment.validate()?;
    if next_states.is_empty() || next_states.len() > deployment.max_token_outputs {
        return Err(Kcc20Error::InvalidOutputCount);
    }
    for state in next_states { deployment.validate_state(state)?; }
    let mut amounts = Vec::with_capacity(next_states.len() * 8);
    let mut owners = Vec::with_capacity(next_states.len() * 32);
    let mut owner_schemes = Vec::with_capacity(next_states.len());
    let mut borrow_guards = Vec::with_capacity(next_states.len() * 32);
    let mut borrow_schemes = Vec::with_capacity(next_states.len());
    let mut commitments = Vec::with_capacity(next_states.len() * 32);
    for state in next_states {
        amounts.extend_from_slice(&encode_amount(state.amount)?);
        owners.extend_from_slice(&state.owner);
        owner_schemes.push(state.owner_scheme);
        borrow_guards.extend_from_slice(&state.borrow_guard);
        borrow_schemes.push(state.borrow_scheme);
        commitments.extend_from_slice(&state.extension_commitment);
    }
    let mut out = Vec::new();
    for field in [&amounts[..], &owners[..], &owner_schemes[..], &borrow_guards[..],
                  &borrow_schemes[..], &commitments[..], witness] {
        push_minimal(&mut out, field)?;
    }
    out.push(0x04);
    out.extend_from_slice(&deployment.transfer_tag);
    Ok(out)
}

/// Test-only compatibility helper for legacy vectors. Production callers
/// cannot use this default descriptor; they must supply authenticated KCC-1
/// deployment metadata to encode_transfer_arguments_for_deployment.
pub fn encode_transfer_arguments(next_states: &[Kcc20State], witness: &[u8]) -> Result<Vec<u8>> {
    let deployment = Kcc20Deployment {
        covenant_id: [1u8; 32].into(),
        artifact_digest: [1u8; 32].into(),
        transfer_tag: TRANSFER_TAG,
        delegator_tag: DELEGATOR_TAG,
        max_token_inputs: DEFAULT_MAX_TOKEN_INPUTS,
        max_token_outputs: DEFAULT_MAX_TOKEN_OUTPUTS,
        supported_owner_schemes: vec![0x00, 0x01, 0x02, 0x03, 0x04],
    };
    encode_transfer_arguments_for_deployment(next_states, witness, &deployment)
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
            amount: 1000, owner: [0x11; 32], owner_scheme: 3, borrow_scheme: 2,
            borrow_guard: [0x24; 32], extension_commitment: [0x99; 32],
        };
        let encoded = encode_state(&s).unwrap();
        assert_eq!(encoded.len(), 112);
        assert_eq!(&encoded[..9], &[8, 0xe8, 3, 0, 0, 0, 0, 0, 0]);
        assert_eq!(encoded[9], 32);
        assert_eq!(&encoded[10..42], &[0x11; 32]);
        // Distinct values make a borrow_scheme/borrow_guard swap observable.
        // This is the exact byte layout used by Kcc20Protocol.kt.
        assert_eq!(&encoded[42..44], &[1, 3]);
        assert_eq!(&encoded[44..46], &[1, 2]);
        assert_eq!(encoded[46], 32);
        assert_eq!(&encoded[47..79], &[0x24; 32]);
        assert_eq!(encoded[79], 32);
        assert_eq!(&encoded[80..112], &[0x99; 32]);
        assert_eq!(decode_state(&encoded).unwrap(), s);
    }

    #[test]
    fn state_decode_round_trips_canonical_112_byte_state() {
        let original = Kcc20State {
            amount: 9_876_543,
            owner: [0x42; 32],
            owner_scheme: 1,
            borrow_scheme: 2,
            borrow_guard: [0x24; 32],
            extension_commitment: [0x99; 32],
        };
        let encoded = encode_state(&original).unwrap();
        assert_eq!(decode_state(&encoded).unwrap(), original);
    }

    #[test]
    fn state_decode_rejects_wrong_lengths_and_unsupported_schemes() {
        let valid = encode_state(&state(100, 1)).unwrap();
        assert_eq!(decode_state(&valid[..111]), Err(Kcc20Error::InvalidProgram));
        let mut invalid_scheme = valid;
        // owner_scheme payload follows its one-byte PushExplicit length.
        invalid_scheme[43] = 0x05;
        assert_eq!(decode_state(&invalid_scheme), Err(Kcc20Error::UnsupportedOwnerScheme(0x05)));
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
    fn normal_transfer_preserves_borrow_policy_without_invoking_borrow_path() {
        let mut input = state(1000, 1);
        input.borrow_scheme = 0x01;
        input.borrow_guard = [0x55; 32];
        let mut output = state(1000, 2);
        output.borrow_scheme = 0x01;
        output.borrow_guard = [0x55; 32];
        assert_eq!(validate_normal_transition(&[input], &[output], 3, 3), Ok(()));
    }

    #[test]
    fn normal_transfer_preserves_opaque_extension_commitment() {
        let mut input = state(1000, 1);
        input.extension_commitment = [0x42; 32];
        let mut output = state(1000, 2);
        output.extension_commitment = [0x42; 32];
        assert_eq!(validate_normal_transition(&[input.clone()], &[output.clone()], 3, 3), Ok(()));
        output.extension_commitment = [0x43; 32];
        assert_eq!(
            validate_normal_transition(&[input], &[output], 3, 3),
            Err(Kcc20Error::ExtensionMismatch)
        );
    }

    #[test]
    fn borrowed_token_transition_allows_only_leader_delta() {
        let mut leader = state(100, 1);
        leader.borrow_scheme = 0x01;
        leader.borrow_guard = 20u64.to_le_bytes().into_iter()
            .chain([0u8; 24]).collect::<Vec<_>>().try_into().unwrap();
        let mut successor = leader.clone();
        successor.amount = 121;
        let other_input = state(50, 3);
        let other_output = other_input.clone();
        let delta = validate_borrowed_token_transition(
            &[leader.clone(), other_input.clone()],
            &[successor.clone(), other_output.clone()],
        );
        assert_eq!(delta, Ok(21));
        let mut invalid_other_output = other_output.clone();
        invalid_other_output.amount = 52;
        assert_eq!(
            validate_borrowed_token_transition(
                &[leader, other_input],
                &[successor, invalid_other_output],
            ),
            Err(Kcc20Error::AmountNotConserved)
        );
    }

    #[test]
    fn borrowed_token_transition_rejects_changed_guard_and_owner() {
        let mut leader = state(100, 1);
        leader.borrow_scheme = 0x01;
        let mut successor = leader.clone();
        successor.amount = 101;
        successor.borrow_guard[0] = 1;
        assert_eq!(
            validate_borrowed_token_transition(&[leader.clone()], &[successor.clone()]),
            Err(Kcc20Error::BorrowedStateChanged)
        );
        successor.borrow_guard = leader.borrow_guard;
        successor.owner = [9; 32];
        assert_eq!(
            validate_borrowed_token_transition(&[leader], &[successor]),
            Err(Kcc20Error::BorrowedStateChanged)
        );
    }

    #[test]
    fn transfer_arguments_end_with_official_dispatch_tag() {
        let encoded = encode_transfer_arguments(&[state(600, 2)], &[0]).unwrap();
        assert!(encoded.ends_with(&[0x04, 0x79, 0xc7, 0x1c, 0x23]));
    }

    #[test]
    fn normal_reference_unlocking_script_encodes_signature_inside_witness() {
        let signature = [vec![0x44; 64], vec![0x01]].concat();
        let program = vec![0x51; REFERENCE_PROGRAM_LENGTH];
        let script = build_reference_unlocking_script(
            &signature, &[state(10, 2)], &[0x00], &program
        ).unwrap();
        let witness = [vec![0x00], signature].concat();
        let encoded_witness = [vec![witness.len() as u8], witness].concat();
        assert!(script.windows(encoded_witness.len()).any(|w| w == encoded_witness));
    }

    #[test]
    fn delegator_unlocking_script_contains_real_sighash_signature_and_dispatch() {
        let signature = [vec![0x44; 64], vec![0x01]].concat();
        let program = vec![0x51; REFERENCE_PROGRAM_LENGTH];
        // Use a valid pinned program assembled from the embedded reference artifact.
        let mut valid_program = vec![0x6b];
        valid_program.extend_from_slice(&encode_reference_state_145(&state(10, 2)).unwrap());
        valid_program.extend_from_slice(&pinned_reference_suffix().unwrap());
        assert_eq!(valid_program.len(), REFERENCE_PROGRAM_LENGTH);
        let script = build_reference_delegator_unlocking_script(&signature, &valid_program).unwrap();
        assert!(script.windows(4).any(|w| w == DELEGATOR_TAG));
        assert!(script.windows(65).any(|w| w == signature.as_slice()));
        assert!(script.ends_with(&{
            let mut pushed = Vec::with_capacity(valid_program.len() + 4);
            push_minimal(&mut pushed, &valid_program).unwrap();
            pushed
        }));
        let _ = program;
    }

    #[test]
    fn normal_reference_unlocking_script_rejects_borrow_path_prefix() {
        let signature = [vec![0x44; 64], vec![0x01]].concat();
        let program = vec![0x51; REFERENCE_PROGRAM_LENGTH];
        assert!(matches!(
            build_reference_unlocking_script(&signature, &[state(10, 2)], &[0x01], &program),
            Err(Kcc20Error::InvalidWitness)
        ));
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

    fn borrowed_state(amount: u64, scheme: u8, guard: [u8; 32]) -> Kcc20State {
        Kcc20State {
            amount,
            owner: [0x31; 32],
            owner_scheme: 1,
            borrow_scheme: scheme,
            borrow_guard: guard,
            extension_commitment: [0x77; 32],
        }
    }

    #[test]
    fn borrow_threshold_requires_strict_increase_and_preserves_guard() {
        let mut guard = [0u8; 32];
        guard[..8].copy_from_slice(&5u64.to_le_bytes());
        let leader = borrowed_state(100, 1, guard);
        let successor = borrowed_state(106, 1, guard);
        assert_eq!(validate_borrowed_receive(&leader, &successor, &[1], 10, 10), Ok(()));

        let equal_threshold = borrowed_state(105, 1, guard);
        assert_eq!(
            validate_borrowed_receive(&leader, &equal_threshold, &[1], 10, 10),
            Err(Kcc20Error::BorrowThresholdNotExceeded)
        );
        let changed_guard = borrowed_state(106, 1, [0x55; 32]);
        assert_eq!(
            validate_borrowed_receive(&leader, &changed_guard, &[1], 10, 10),
            Err(Kcc20Error::BorrowGuardMismatch)
        );
    }

    #[test]
    fn borrow_schnorr_requires_65_byte_signature_payload_and_preserves_guard() {
        let guard = [0x42; 32];
        let leader = borrowed_state(100, 2, guard);
        let successor = borrowed_state(101, 2, guard);
        let mut witness = vec![1];
        witness.extend_from_slice(&[0x33; 65]);
        assert_eq!(validate_borrowed_receive(&leader, &successor, &witness, 20, 20), Ok(()));
        witness.pop();
        assert_eq!(
            validate_borrowed_receive(&leader, &successor, &witness, 20, 20),
            Err(Kcc20Error::InvalidWitness)
        );
    }

    #[test]
    fn borrow_hash_chain_requires_matching_next_guard_and_successor_guard() {
        let next_guard = [0x19; 32];
        let one_time_key = [0x28; 32];
        let mut preimage = Vec::with_capacity(64);
        preimage.extend_from_slice(&next_guard);
        preimage.extend_from_slice(&one_time_key);
        let current_guard = *blake3::hash(&preimage).as_bytes();
        let leader = borrowed_state(100, 3, current_guard);
        let successor = borrowed_state(101, 3, next_guard);
        let mut witness = vec![1];
        witness.extend_from_slice(&next_guard);
        witness.extend_from_slice(&one_time_key);
        witness.extend_from_slice(&[0x44; 65]);
        assert_eq!(validate_borrowed_receive(&leader, &successor, &witness, 20, 20), Ok(()));

        let wrong_successor = borrowed_state(101, 3, [0x55; 32]);
        assert_eq!(
            validate_borrowed_receive(&leader, &wrong_successor, &witness, 20, 20),
            Err(Kcc20Error::BorrowGuardMismatch)
        );
    }

    #[test]
    fn borrow_rejects_changed_owner_or_reduced_kas_value() {
        let guard = [0x42; 32];
        let leader = borrowed_state(100, 1, guard);
        let mut changed_owner = borrowed_state(101, 1, guard);
        changed_owner.owner[0] ^= 1;
        assert_eq!(
            validate_borrowed_receive(&leader, &changed_owner, &[1], 20, 20),
            Err(Kcc20Error::BorrowedStateChanged)
        );
        let successor = borrowed_state(101, 1, guard);
        assert_eq!(
            validate_borrowed_receive(&leader, &successor, &[1], 19, 20),
            Err(Kcc20Error::BorrowedOutputKasReduced)
        );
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
) -> Result<()> {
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
    let message = Message::from_digest_slice(&digest.as_bytes())
        .map_err(|_| Kcc20Error::InvalidWitness)?;
    signature.verify(&message, &public_key)
        .map_err(|_| Kcc20Error::InvalidWitness)
}


pub const REFERENCE_TEMPLATE_HASH: [u8; 32] = [
    0x97,0x03,0x11,0x2e,0xe6,0xe3,0x55,0x51,0x07,0xcd,0x16,0x88,0x58,0x99,0x2b,0x77,
    0xd3,0xb7,0x4f,0x65,0x52,0x05,0xb2,0xb4,0x63,0xb1,0xf9,0xec,0x2e,0xc7,0x3c,0xf7
];
pub const REFERENCE_PROGRAM_LENGTH: usize = 4031;
pub const REFERENCE_STATE_OFFSET: usize = 1;
pub const REFERENCE_STATE_LENGTH: usize = 145;
pub const REFERENCE_SUFFIX_LENGTH: usize = 3885;
pub const KCC20_MAX_STANDARD_STORAGE_MASS: u64 = 500_000;

/// Decode the exact compressed reference artifact shipped with the Android app.
/// It is a build-time pinned resource, never fetched from an untrusted indexer.
fn pinned_reference_suffix() -> Result<Vec<u8>> {
    const ARTIFACT: &str = include_str!("../../app/src/main/resources/kcc20-ref-code.bin.gz.b64");
    let compact: String = ARTIFACT.chars().filter(|c| !c.is_ascii_whitespace()).collect();
    let compressed = base64::engine::general_purpose::STANDARD
        .decode(compact.as_bytes()).map_err(|_| Kcc20Error::InvalidProgram)?;
    let mut decoder = flate2::read::GzDecoder::new(compressed.as_slice());
    let mut suffix = Vec::with_capacity(REFERENCE_SUFFIX_LENGTH);
    decoder.read_to_end(&mut suffix).map_err(|_| Kcc20Error::InvalidProgram)?;
    if suffix.len() != REFERENCE_SUFFIX_LENGTH {
        return Err(Kcc20Error::InvalidProgram);
    }
    Ok(suffix)
}

/// Encode all seven KCC-20 state fields including the repeated 32-byte template
/// hash (145 bytes total, not the shorter 112-byte state payload helper above).
pub fn encode_reference_state_145(state: &Kcc20State) -> Result<[u8; REFERENCE_STATE_LENGTH]> {
    validate_state(state)?;
    let mut out = Vec::with_capacity(REFERENCE_STATE_LENGTH);
    push_explicit(&mut out, &REFERENCE_TEMPLATE_HASH)?;
    push_explicit(&mut out, &encode_amount(state.amount)?)?;
    push_explicit(&mut out, &state.owner)?;
    push_explicit(&mut out, &[state.owner_scheme])?;
    push_explicit(&mut out, &[state.borrow_scheme])?;
    push_explicit(&mut out, &state.borrow_guard)?;
    push_explicit(&mut out, &state.extension_commitment)?;
    out.try_into().map_err(|_| Kcc20Error::InvalidProgram)
}

fn decode_reference_state_145(bytes: &[u8]) -> Result<Kcc20State> {
    if bytes.len() != REFERENCE_STATE_LENGTH { return Err(Kcc20Error::InvalidProgram); }
    let expected_lengths = [32usize, 8, 32, 1, 1, 32, 32];
    let mut cursor = 0usize;
    let mut fields: Vec<&[u8]> = Vec::with_capacity(7);
    for expected in expected_lengths {
        if bytes.get(cursor).copied() != Some(expected as u8) {
            return Err(Kcc20Error::InvalidProgram);
        }
        cursor += 1;
        let end = cursor.checked_add(expected).ok_or(Kcc20Error::InvalidProgram)?;
        fields.push(bytes.get(cursor..end).ok_or(Kcc20Error::InvalidProgram)?);
        cursor = end;
    }
    if cursor != bytes.len() || fields[0] != REFERENCE_TEMPLATE_HASH {
        return Err(Kcc20Error::InvalidProgram);
    }
    if fields[1][7] & 0x80 != 0 { return Err(Kcc20Error::InvalidAmount); }
    let amount = u64::from_le_bytes(fields[1].try_into().map_err(|_| Kcc20Error::InvalidAmount)?);
    let state = Kcc20State {
        amount,
        owner: fields[2].try_into().map_err(|_| Kcc20Error::InvalidProgram)?,
        owner_scheme: fields[3][0],
        borrow_scheme: fields[4][0],
        borrow_guard: fields[5].try_into().map_err(|_| Kcc20Error::InvalidProgram)?,
        extension_commitment: fields[6].try_into().map_err(|_| Kcc20Error::InvalidProgram)?,
    };
    validate_state(&state)?;
    Ok(state)
}

/// Verify a live candidate cell against the app's pinned 4,031-byte reference
/// covenant, its exact P2SH script, and the node-provided KIP-20 family ID.
/// This intentionally rejects Q4/KB/third-party templates until their artifacts
/// are independently pinned in this Rust crate.
pub fn authenticate_reference_cell(
    program: &[u8],
    node_entry: &UtxoEntry,
    expected_family_id: &Hash,
) -> Result<Kcc20State> {
    if program.len() != REFERENCE_PROGRAM_LENGTH || program[0] != 0x6b {
        return Err(Kcc20Error::InvalidProgram);
    }
    let pinned_suffix = pinned_reference_suffix()?;
    if program[REFERENCE_STATE_OFFSET + REFERENCE_STATE_LENGTH..] != pinned_suffix {
        return Err(Kcc20Error::InvalidProgram);
    }
    let state = decode_reference_state_145(
        &program[REFERENCE_STATE_OFFSET..REFERENCE_STATE_OFFSET + REFERENCE_STATE_LENGTH]
    )?;
    let rebuilt_state = encode_reference_state_145(&state)?;
    if program[REFERENCE_STATE_OFFSET..REFERENCE_STATE_OFFSET + REFERENCE_STATE_LENGTH] != rebuilt_state {
        return Err(Kcc20Error::InvalidProgram);
    }

    let digest = blake2b_simd::Params::new().hash_length(32).hash(program);
    let mut expected_script = Vec::with_capacity(35);
    expected_script.extend_from_slice(&[0xaa, 0x20]);
    expected_script.extend_from_slice(digest.as_bytes());
    expected_script.push(0x87);
    if node_entry.script_public_key.version() != 0
        || &*node_entry.script_public_key.script() != expected_script.as_slice() {
        return Err(Kcc20Error::InvalidCellAddress);
    }
    if node_entry.covenant_id.as_ref() != Some(expected_family_id) {
        return Err(Kcc20Error::InvalidCovenantBinding);
    }
    Ok(state)
}



/// Application-provided trust root for KCC-1 deployment artifacts.
///
/// Implementations MUST verify the signature over the canonical manifest and
/// prove that the manifest binds the supplied artifact bytes to expected_digest.
/// A plain hash comparison is integrity checking, not provenance authentication.
pub trait Kcc20ArtifactTrustStore: Send + Sync {
    fn verify_signed_artifact_manifest(
        &self,
        signed_manifest: &[u8],
        artifact_bytes: &[u8],
        expected_digest: &Hash,
    ) -> bool;
}

/// A deployment descriptor that has crossed the configured artifact trust
/// boundary. Its fields are private so production builders cannot construct
/// this value by merely copying untrusted RPC metadata.
pub struct AuthenticatedKcc20Artifact {
    deployment: Kcc20Deployment,
    layout: Kcc20ProgramLayout,
    program_template: Vec<u8>,
}

impl AuthenticatedKcc20Artifact {
    pub fn authenticate(
        deployment: Kcc20Deployment,
        layout: Kcc20ProgramLayout,
        artifact_bytes: &[u8],
        signed_manifest: &[u8],
        program_template: &[u8],
        trust_store: &dyn Kcc20ArtifactTrustStore,
    ) -> Result<Self> {
        deployment.validate()?;
        layout.validate()?;
        if artifact_bytes.is_empty()
            || signed_manifest.is_empty()
            || *blake3::hash(artifact_bytes).as_bytes() != deployment.artifact_digest.as_bytes()
            || !trust_store.verify_signed_artifact_manifest(
                signed_manifest, artifact_bytes, &deployment.artifact_digest
            )
        {
            return Err(Kcc20Error::ArtifactAuthenticationFailed);
        }
        layout.verify_program(program_template)?;
        Ok(Self {
            deployment,
            layout,
            program_template: program_template.to_vec(),
        })
    }

    pub fn deployment(&self) -> &Kcc20Deployment {
        &self.deployment
    }

    pub fn authenticate_cell(
        &self,
        program: &[u8],
        node_entry: &UtxoEntry,
    ) -> Result<Kcc20State> {
        authenticate_deployment_cell(
            program, node_entry, &self.deployment, &self.layout
        )
    }

    /// Construct a successor covenant output from the authenticated program
    /// template. Only the ABI-declared mutable state range is replaced.
    pub fn build_continuation_output(
        &self,
        state: &Kcc20State,
        kas_value: u64,
        authorizing_input: u16,
    ) -> Result<TransactionOutput> {
        self.deployment.validate_state(state)?;
        if kas_value == 0 {
            return Err(Kcc20Error::InvalidStorageMass);
        }
        let encoded_state = encode_state(state)?;
        if encoded_state.len() != self.layout.state_length {
            return Err(Kcc20Error::InvalidProgram);
        }
        let state_end = self.layout.state_offset.checked_add(self.layout.state_length)
            .ok_or(Kcc20Error::InvalidProgram)?;
        let mut program = self.program_template.clone();
        let target = program.get_mut(self.layout.state_offset..state_end)
            .ok_or(Kcc20Error::InvalidProgram)?;
        target.copy_from_slice(&encoded_state);
        self.layout.verify_program(&program)?;

        let digest = blake2b_simd::Params::new().hash_length(32).hash(&program);
        let mut p2sh_script = Vec::with_capacity(35);
        p2sh_script.extend_from_slice(&[0xaa, 0x20]);
        p2sh_script.extend_from_slice(digest.as_bytes());
        p2sh_script.push(0x87);
        let script_public_key = ScriptPublicKey::new(0, p2sh_script.into());
        let binding = CovenantBinding::new(authorizing_input, self.deployment.covenant_id);
        Ok(TransactionOutput::with_covenant(kas_value, script_public_key, Some(binding)))
    }
}

/// Decode the canonical KCC-1 PushExplicit encoding of the six KCC-20 state
/// fields. The state slice is supplied by the authenticated deployment ABI;
/// this parser does not assume a fixed location inside the covenant program.
pub fn decode_deployment_state(bytes: &[u8]) -> Result<Kcc20State> {
    let lengths = [8usize, 32, 1, 1, 32, 32];
    let mut cursor = 0usize;
    let mut fields: Vec<&[u8]> = Vec::with_capacity(lengths.len());
    for expected in lengths {
        if bytes.get(cursor).copied() != Some(expected as u8) {
            return Err(Kcc20Error::InvalidProgram);
        }
        cursor += 1;
        let end = cursor.checked_add(expected).ok_or(Kcc20Error::InvalidProgram)?;
        fields.push(bytes.get(cursor..end).ok_or(Kcc20Error::InvalidProgram)?);
        cursor = end;
    }
    if cursor != bytes.len() || fields[0][7] & 0x80 != 0 {
        return Err(Kcc20Error::InvalidProgram);
    }
    let state = Kcc20State {
        amount: u64::from_le_bytes(fields[0].try_into().map_err(|_| Kcc20Error::InvalidAmount)?),
        owner: fields[1].try_into().map_err(|_| Kcc20Error::InvalidProgram)?,
        owner_scheme: fields[2][0],
        borrow_scheme: fields[3][0],
        borrow_guard: fields[4].try_into().map_err(|_| Kcc20Error::InvalidProgram)?,
        extension_commitment: fields[5].try_into().map_err(|_| Kcc20Error::InvalidProgram)?,
    };
    validate_state(&state)?;
    Ok(state)
}

/// Authenticate a KCC-20 cell using a deployment-specific KCC-1 layout.
/// The caller must authenticate the artifact provenance before constructing
/// the descriptor; the covenant ID is then bound to the node-provided UTXO.
pub fn authenticate_deployment_cell(
    program: &[u8],
    node_entry: &UtxoEntry,
    deployment: &Kcc20Deployment,
    layout: &Kcc20ProgramLayout,
) -> Result<Kcc20State> {
    deployment.validate()?;
    layout.verify_program(program)?;
    if node_entry.covenant_id.as_ref() != Some(&deployment.covenant_id) {
        return Err(Kcc20Error::InvalidCovenantBinding);
    }
    let state_end = layout.state_offset.checked_add(layout.state_length)
        .ok_or(Kcc20Error::InvalidProgram)?;
    let state = decode_deployment_state(
        program.get(layout.state_offset..state_end).ok_or(Kcc20Error::InvalidProgram)?
    )?;
    deployment.validate_state(&state)?;
    let digest = blake2b_simd::Params::new().hash_length(32).hash(program);
    let mut expected_script = Vec::with_capacity(35);
    expected_script.extend_from_slice(&[0xaa, 0x20]);
    expected_script.extend_from_slice(digest.as_bytes());
    expected_script.push(0x87);
    if node_entry.script_public_key.version() != 0
        || node_entry.script_public_key.script() != expected_script.as_slice() {
        return Err(Kcc20Error::InvalidCellAddress);
    }
    Ok(state)
}

/// A token cell whose redeem program has been authenticated against its exact
/// node-selected UTXO. The outpoint is retained beside the decoded state so a
/// caller cannot accidentally reorder states independently of their inputs.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct AuthenticatedKcc20Cell {
    pub outpoint: TransactionOutpoint,
    pub state: Kcc20State,
    /// Exact redeem program authenticated against this node UTXO.
    pub program: Vec<u8>,
}

/// Authenticate every selected reference-template token cell as one bounded
/// batch. `max_token_inputs` must come from the authenticated deployment
/// descriptor, not a UI constant. Each tuple is (node-selected outpoint, node
/// UTXO entry, recovered redeem program). Programs are supplied per outpoint.
///
/// This function does not discover historical redeem programs. Callers must
/// recover each program from the chain's spend history and bind it to the
/// matching outpoint before calling; missing or duplicate cells fail closed.
pub fn authenticate_reference_cells(
    cells: &[(TransactionOutpoint, UtxoEntry, Vec<u8>)],
    expected_family_id: &Hash,
    max_token_inputs: usize,
) -> Result<Vec<AuthenticatedKcc20Cell>> {
    // The limit comes from the detected, authenticated deployment descriptor;
    // do not silently assume every KCC-20 family uses the reference template's
    // input count.
    if max_token_inputs == 0 || cells.is_empty() || cells.len() > max_token_inputs {
        return Err(Kcc20Error::InvalidInputCount);
    }

    let mut authenticated = Vec::with_capacity(cells.len());
    for (index, (outpoint, entry, program)) in cells.iter().enumerate() {
        if cells[..index].iter().any(|(prior, _, _)| prior == outpoint) {
            return Err(Kcc20Error::InvalidCovenantBinding);
        }
        let state = authenticate_reference_cell(program, entry, expected_family_id)?;
        authenticated.push(AuthenticatedKcc20Cell {
            outpoint: outpoint.clone(),
            state,
            program: program.clone(),
        });
    }
    Ok(authenticated)
}

/// Enforce KIP-20 family input ordering and exact ordered continuation bindings.
/// The caller supplies the output indexes decoded from the leader's transfer
/// next_states; any extra/missing/reordered family continuation fails closed.
/// Production KIP-20 binding validation. Limits are sourced from the
/// authenticated deployment descriptor; no crate-wide token-family defaults
/// are used to accept a deployment's transaction shape.
pub fn verify_kip20_family_bindings_for_deployment(
    transaction: &impl VerifiableTransaction,
    leader_input_index: usize,
    expected_continuation_outputs: &[usize],
    deployment: &Kcc20Deployment,
) -> Result<Hash> {
    deployment.validate()?;
    if leader_input_index >= transaction.inputs().len() {
        return Err(Kcc20Error::InvalidCovenantBinding);
    }
    let leader_id = transaction.utxo(leader_input_index)
        .and_then(|entry| entry.covenant_id)
        .ok_or(Kcc20Error::InvalidCovenantBinding)?;

    let family_inputs: Vec<usize> = (0..transaction.inputs().len())
        .filter(|index| transaction.utxo(*index).and_then(|entry| entry.covenant_id) == Some(leader_id))
        .collect();
    if family_inputs.first().copied() != Some(leader_input_index)
        || family_inputs.is_empty()
        || family_inputs.len() > deployment.max_token_inputs {
        return Err(Kcc20Error::InvalidCovenantBinding);
    }

    let actual_outputs: Vec<usize> = transaction.outputs().iter().enumerate()
        .filter_map(|(index, output)| output.covenant
            .filter(|binding| binding.covenant_id == leader_id)
            .map(|_| index))
        .collect();
    if actual_outputs != expected_continuation_outputs
        || actual_outputs.is_empty()
        || actual_outputs.len() > deployment.max_token_outputs {
        return Err(Kcc20Error::InvalidCovenantBinding);
    }
    for output_index in actual_outputs {
        let binding = transaction.outputs()[output_index].covenant
            .ok_or(Kcc20Error::InvalidCovenantBinding)?;
        if binding.authorizing_input as usize != leader_input_index {
            return Err(Kcc20Error::InvalidCovenantBinding);
        }
    }
    Ok(leader_id)
}

/// Test-only compatibility wrapper for the former default-limit validator.
#[cfg(test)]
pub fn verify_kip20_family_bindings(
    transaction: &impl VerifiableTransaction,
    leader_input_index: usize,
    expected_continuation_outputs: &[usize],
) -> Result<Hash> {
    let deployment = Kcc20Deployment {
        covenant_id: Hash::default(),
        artifact_digest: Hash::default(),
        transfer_tag: TRANSFER_TAG,
        delegator_tag: DELEGATOR_TAG,
        max_token_inputs: DEFAULT_MAX_TOKEN_INPUTS,
        max_token_outputs: DEFAULT_MAX_TOKEN_OUTPUTS,
        supported_owner_schemes: vec![0x00, 0x01, 0x02, 0x03, 0x04],
    };
    verify_kip20_family_bindings_for_deployment(
        transaction,
        leader_input_index,
        expected_continuation_outputs,
        &deployment,
    )
}

/// Node-consensus mass/fee quote for a fully populated KCC-20 transaction.
/// Call after assigning final signature scripts and v1 compute budgets. This
/// includes KIP-0009 contextual storage mass; it does not invent a KCC fee rule.
pub fn calculate_kcc20_consensus_mass_and_fee(
    transaction: &kaspa_consensus_core::tx::Transaction,
    populated: &impl VerifiableTransaction,
    params: &kaspa_consensus_core::config::params::Params,
) -> Result<(u64, u64, u64, u64)> {
    use kaspa_consensus_core::mass::{Mass, MassCalculator as ConsensusMassCalculator};
    // Never combine contextual UTXOs from one transaction with another tx's outputs.
    if !std::ptr::eq(transaction, populated.tx())
        || transaction.inputs.is_empty()
        || transaction.outputs.is_empty()
        || transaction.outputs.iter().any(|output| output.value == 0)
    {
        return Err(Kcc20Error::InvalidStorageMass);
    }
    let calculator = ConsensusMassCalculator::new_with_consensus_params(params);
    let non_contextual = calculator.calc_non_contextual_masses(transaction);
    let contextual = calculator.calc_contextual_masses(populated)
        .ok_or(Kcc20Error::InvalidStorageMass)?;
    if contextual.storage_mass > KCC20_MAX_STANDARD_STORAGE_MASS {
        return Err(Kcc20Error::InvalidStorageMass);
    }
    let total = Mass::new(non_contextual, contextual);
    let normalized_mass = total.normalized_max(&params.block_mass_cofactors());
    // The 500,000 KCC-20 guide limit applies to contextual storage mass,
    // not the normalized total compute/transient/storage mass.
    let relay_fee = kaspa_wallet_core::tx::mass::calc_minimum_required_transaction_relay_fee(normalized_mass);
    Ok((normalized_mass, non_contextual.compute_mass, contextual.storage_mass, relay_fee))
}


/// Rebuild a KCC-20 reference cell's exact P2SH script and KIP-20 continuation
/// binding. This is an output-construction primitive; callers must still fund
/// the transaction, populate every input UTXO, calculate final mass/fee and
/// pass the transaction through the consensus script engine before submission.
pub fn build_reference_continuation_output(
    state: &Kcc20State,
    kas_value: u64,
    family_id: Hash,
    authorizing_input: u16,
) -> Result<TransactionOutput> {
    let suffix = pinned_reference_suffix()?;
    let state_bytes = encode_reference_state_145(state)?;
    let mut program = Vec::with_capacity(REFERENCE_PROGRAM_LENGTH);
    program.push(0x6b);
    program.extend_from_slice(&state_bytes);
    program.extend_from_slice(&suffix);
    if program.len() != REFERENCE_PROGRAM_LENGTH {
        return Err(Kcc20Error::InvalidProgram);
    }
    let script_hash = blake2b_simd::Params::new().hash_length(32).hash(&program);
    let mut p2sh_script = Vec::with_capacity(35);
    p2sh_script.extend_from_slice(&[0xaa, 0x20]);
    p2sh_script.extend_from_slice(script_hash.as_bytes());
    p2sh_script.push(0x87);
    let spk = ScriptPublicKey::new(0, p2sh_script.into());
    let binding = CovenantBinding::new(authorizing_input, family_id);
    Ok(TransactionOutput::with_covenant(kas_value, spk, Some(binding)))
}

/// Strictly authenticate a candidate reference program without trusting its
/// own embedded template hash. Exposed for the native JNI verification boundary.
pub fn verify_reference_program_bytes(program: &[u8]) -> Result<Kcc20State> {
    if program.len() != REFERENCE_PROGRAM_LENGTH || program[0] != 0x6b {
        return Err(Kcc20Error::InvalidProgram);
    }
    let suffix = pinned_reference_suffix()?;
    if program[REFERENCE_STATE_OFFSET + REFERENCE_STATE_LENGTH..] != suffix {
        return Err(Kcc20Error::InvalidProgram);
    }
    let state = decode_reference_state_145(
        &program[REFERENCE_STATE_OFFSET..REFERENCE_STATE_OFFSET + REFERENCE_STATE_LENGTH]
    )?;
    if encode_reference_state_145(&state)?.as_slice()
        != &program[REFERENCE_STATE_OFFSET..REFERENCE_STATE_OFFSET + REFERENCE_STATE_LENGTH] {
        return Err(Kcc20Error::InvalidProgram);
    }
    Ok(state)
}


/// Execute every populated input using the same Rusty-Kaspa v2.3.0 transaction
/// script engine and covenant context used by consensus validation. This is
/// not a substitute for node mempool validation (maturity, sequence locks,
/// mass commitment and current UTXO state are still node-enforced).
pub fn execute_kcc20_transaction_scripts(
    populated: &impl VerifiableTransaction,
) -> Result<()> {
    if populated.inputs().is_empty() || (0..populated.inputs().len()).any(|i| populated.utxo(i).is_none()) {
        return Err(Kcc20Error::InvalidWitness);
    }
    let covenant_context = CovenantsContext::from_tx(populated)
        .map_err(|_| Kcc20Error::InvalidCovenantBinding)?;
    let signature_cache = Cache::new(0);
    let reused_values = SigHashReusedValuesUnsync::new();
    let context = EngineCtx::new(&signature_cache)
        .with_reused(&reused_values)
        .with_covenants_ctx(&covenant_context);
    for (index, (input, entry)) in populated.populated_inputs().enumerate() {
        let mut engine = TxScriptEngine::from_transaction_input(
            populated,
            input,
            index,
            entry,
            context,
            EngineFlags::default(),
        );
        engine.execute().map_err(|_| Kcc20Error::InvalidWitness)?;
    }
    Ok(())
}

/// Assemble a non-finalized KCC-20 transaction using only a trust-verified deployment artifact.
/// Token input count, successor program layout and covenant ID come from the
/// authenticated artifact; this path never loads the embedded reference template.
/// Inputs must be ordered with covenant-family inputs first, then KAS funding inputs.
/// Each input's signature_script must be a correctly sized placeholder for its
/// final native-generated unlocking script. The returned transaction remains
/// non-finalized so signatures can be calculated over its fixed inputs/outputs.
pub fn assemble_authenticated_transfer_with_fee(
    artifact: &AuthenticatedKcc20Artifact,
    inputs: Vec<Kcc20BuildInput>,
    input_states: &[Kcc20State],
    next_states: &[Kcc20State],
    token_output_kas_values: &[u64],
    change_script: ScriptPublicKey,
    fee_rate_sompi_per_gram: u64,
    params: &kaspa_consensus_core::config::params::Params,
) -> Result<(Transaction, Vec<UtxoEntry>, u64, u64)> {
    let deployment = artifact.deployment();
    deployment.validate_transition(input_states, next_states)?;
    if inputs.is_empty() || input_states.is_empty()
        || inputs.len() < input_states.len()
        || token_output_kas_values.len() != next_states.len()
        || fee_rate_sompi_per_gram == 0
    { return Err(Kcc20Error::InvalidInputCount); }
    let family_id = deployment.covenant_id;
    let family_count = inputs.iter().filter(|i| i.entry.covenant_id == Some(family_id)).count();
    if family_count != input_states.len() || family_count > deployment.max_token_inputs
        || inputs.iter().take(family_count).any(|i| i.entry.covenant_id != Some(family_id))
        || inputs.iter().skip(family_count).any(|i| i.entry.covenant_id == Some(family_id))
    { return Err(Kcc20Error::InvalidCovenantBinding); }
    let mut token_kas_total = 0u64;
    for value in token_output_kas_values {
        if *value == 0 { return Err(Kcc20Error::InvalidStorageMass); }
        token_kas_total = token_kas_total.checked_add(*value).ok_or(Kcc20Error::InvalidStorageMass)?;
    }
    let input_total = inputs.iter().try_fold(0u64, |sum, input|
        sum.checked_add(input.entry.amount).ok_or(Kcc20Error::InvalidStorageMass))?;
    if input_total <= token_kas_total { return Err(Kcc20Error::InvalidStorageMass); }
    let entries: Vec<UtxoEntry> = inputs.iter().map(|i| i.entry.clone()).collect();
    let mut fee = 0u64;
    for _ in 0..8 {
        let change = input_total.checked_sub(token_kas_total).and_then(|v| v.checked_sub(fee))
            .ok_or(Kcc20Error::InvalidStorageMass)?;
        if change == 0 { return Err(Kcc20Error::InvalidStorageMass); }
        let tx_inputs = inputs.iter().map(|input| TransactionInput::new_with_compute_budget(
            input.outpoint, input.signature_script.clone(), input.sequence, input.compute_budget
        )).collect();
        let mut outputs = Vec::with_capacity(next_states.len() + 1);
        for (state, kas_value) in next_states.iter().zip(token_output_kas_values.iter()) {
            outputs.push(artifact.build_continuation_output(state, *kas_value, 0)?);
        }
        outputs.push(TransactionOutput::new(change, change_script.clone()));
        let tx = Transaction::new_non_finalized(1, tx_inputs, outputs, 0, SUBNETWORK_ID_NATIVE, 0, Vec::new());
        let populated = kaspa_consensus_core::tx::PopulatedTransaction::new(&tx, entries.clone());
        let (mass, _compute_mass, storage_mass, relay_fee) = calculate_kcc20_consensus_mass_and_fee(&tx, &populated, params)?;
        // Keep the transaction non-finalized: callers must insert every
        // native-generated unlocking script before finalization. The builder
        // inputs carry correctly sized placeholder scripts so this mass/fee
        // estimate includes the eventual witness sizes.
        tx.set_storage_mass(storage_mass);
        let required_fee = mass.checked_mul(fee_rate_sompi_per_gram)
            .ok_or(Kcc20Error::InvalidStorageMass)?.max(relay_fee);
        if required_fee == fee { return Ok((tx, entries, fee, mass)); }
        fee = required_fee;
    }
    Err(Kcc20Error::InvalidStorageMass)
}
/// Sign every input of a normal KCC-20 reference transfer, converge the
/// final fee against the actual unlocking scripts, then execute every input in
/// the Rusty-Kaspa consensus script engine. Input order is token leader,
/// token delegator cells, then ordinary KAS funding inputs.
pub fn sign_reprice_and_validate_reference_transfer(
    mut transaction: Transaction,
    entries: Vec<UtxoEntry>,
    signer: &crate::native_signer::NativeKaspaSigner,
    token_input_states: &[Kcc20State],
    next_states: &[Kcc20State],
    authenticated_programs: &[Vec<u8>],
    fee_rate_sompi_per_gram: u64,
    params: &kaspa_consensus_core::config::params::Params,
) -> Result<(Transaction, u64, u64)> {
    let token_count = token_input_states.len();
    if token_count == 0
        || token_count > DEFAULT_MAX_TOKEN_INPUTS
        || authenticated_programs.len() != token_count
        || entries.len() != transaction.inputs.len()
        || transaction.inputs.len() <= token_count
        || transaction.outputs.is_empty()
        || fee_rate_sompi_per_gram == 0
    {
        return Err(Kcc20Error::InvalidInputCount);
    }
    if token_input_states.iter().any(|state| validate_state(state).is_err())
        || authenticated_programs.iter().any(|program| verify_reference_program_bytes(program).is_err())
    {
        return Err(Kcc20Error::InvalidProgram);
    }
    let input_total = entries.iter().try_fold(0u64, |sum, entry| {
        sum.checked_add(entry.amount).ok_or(Kcc20Error::InvalidStorageMass)
    })?;
    let fixed_output_total = transaction.outputs[..transaction.outputs.len() - 1]
        .iter().try_fold(0u64, |sum, output| {
            sum.checked_add(output.value).ok_or(Kcc20Error::InvalidStorageMass)
        })?;

    for _ in 0..8 {
        // SIGHASH_ALL commits to outputs. Regenerate every witness after a
        // change-output update; never retain stale signatures between rounds.
        for input in &mut transaction.inputs {
            input.signature_script.clear();
        }
        for index in 0..token_count {
            let populated = kaspa_consensus_core::tx::PopulatedTransaction::new(
                &transaction, entries.clone()
            );
            let script = if index == 0 {
                signer.sign_kcc20_reference_input(
                    &populated, index,
                    token_input_states[index].owner_scheme,
                    &token_input_states[index].owner,
                    next_states, &[0x00], &authenticated_programs[index],
                ).map_err(|_| Kcc20Error::InvalidWitness)?
            } else {
                signer.sign_kcc20_reference_delegator_input(
                    &populated, index,
                    token_input_states[index].owner_scheme,
                    &token_input_states[index].owner,
                    &authenticated_programs[index],
                ).map_err(|_| Kcc20Error::InvalidWitness)?
            };
            transaction.inputs[index].signature_script = script;
        }
        for index in token_count..transaction.inputs.len() {
            let populated = kaspa_consensus_core::tx::PopulatedTransaction::new(
                &transaction, entries.clone()
            );
            let script = signer.sign_kcc20_funding_input(&populated, index)
                .map_err(|_| Kcc20Error::InvalidWitness)?;
            transaction.inputs[index].signature_script = script;
        }

        let populated = kaspa_consensus_core::tx::PopulatedTransaction::new(
            &transaction, entries.clone()
        );
        let (mass, _compute_mass, storage_mass, relay_fee) =
            calculate_kcc20_consensus_mass_and_fee(&transaction, &populated, params)?;
        let required_fee = mass.checked_mul(fee_rate_sompi_per_gram)
            .ok_or(Kcc20Error::InvalidStorageMass)?.max(relay_fee);
        let current_fee = input_total.checked_sub(fixed_output_total)
            .and_then(|value| value.checked_sub(transaction.outputs.last()?.value))
            .ok_or(Kcc20Error::InvalidStorageMass)?;

        if current_fee == required_fee {
            transaction.set_storage_mass(storage_mass);
            transaction.finalize();
            let final_populated = kaspa_consensus_core::tx::PopulatedTransaction::new(
                &transaction, entries
            );
            execute_kcc20_transaction_scripts(&final_populated)?;
            return Ok((transaction, required_fee, mass));
        }

        let change = input_total.checked_sub(fixed_output_total)
            .and_then(|value| value.checked_sub(required_fee))
            .filter(|value| *value > 0)
            .ok_or(Kcc20Error::InvalidStorageMass)?;
        transaction.outputs.last_mut()
            .ok_or(Kcc20Error::InvalidStorageMass)?.value = change;
    }
    Err(Kcc20Error::InvalidStorageMass)
}

/// Finalize a borrowed KCC-20 transfer entirely in native Rust.
///
/// Inputs are ordered with the borrowed receive cell as token input zero,
/// remaining token cells next, and ordinary wallet funding inputs last.
/// Every signature is regenerated after every fee/change adjustment because
/// all authorization paths use SIGHASH_ALL. The borrowed authorization key is
/// independent from the sender's owner/funding key.
pub fn sign_reprice_and_validate_borrow_transfer(
    mut transaction: Transaction,
    entries: Vec<UtxoEntry>,
    signer: &crate::native_signer::NativeKaspaSigner,
    borrow_signer: Option<&crate::native_signer::NativeKaspaSigner>,
    token_input_states: &[Kcc20State],
    next_states: &[Kcc20State],
    authenticated_programs: &[Vec<u8>],
    next_borrow_guard: Option<&[u8; 32]>,
    fee_rate_sompi_per_gram: u64,
    params: &kaspa_consensus_core::config::params::Params,
) -> Result<(Transaction, u64, u64)> {
    let token_count = token_input_states.len();
    if fee_rate_sompi_per_gram == 0
        || token_count == 0
        || token_count > DEFAULT_MAX_TOKEN_INPUTS
        || authenticated_programs.len() != token_count
        || entries.len() != transaction.inputs.len()
        || transaction.inputs.len() <= token_count
        || next_states.is_empty()
        || next_states.len() > DEFAULT_MAX_TOKEN_OUTPUTS
        || transaction.outputs.len() != next_states.len() + 1
    {
        return Err(Kcc20Error::InvalidInputCount);
    }

    // Every program is independently authenticated against its own selected
    // input. The first token input is the borrowed leader; all others delegate.
    for (index, (state, program)) in token_input_states.iter()
        .zip(authenticated_programs.iter()).enumerate()
    {
        validate_state(state)?;
        let program_state = verify_reference_program_bytes(program)?;
        if &program_state != state || entries[index].covenant_id.is_none() {
            return Err(Kcc20Error::InvalidProgram);
        }
    }
    let leader = &token_input_states[0];
    if leader.borrow_scheme == 0 {
        return Err(Kcc20Error::BorrowDisabled);
    }
    if !matches!(leader.borrow_scheme, 0x01..=0x03) {
        return Err(Kcc20Error::UnsupportedBorrowScheme(leader.borrow_scheme));
    }
    if matches!(leader.borrow_scheme, 0x02 | 0x03) && borrow_signer.is_none() {
        return Err(Kcc20Error::InvalidWitness);
    }
    if (leader.borrow_scheme == 0x03) != next_borrow_guard.is_some() {
        return Err(Kcc20Error::InvalidWitness);
    }
    validate_borrowed_token_transition(token_input_states, next_states)?;

    let input_total = entries.iter().try_fold(0u64, |sum, entry| {
        sum.checked_add(entry.amount).ok_or(Kcc20Error::InvalidStorageMass)
    })?;
    let fixed_output_total = transaction.outputs[..transaction.outputs.len() - 1]
        .iter().try_fold(0u64, |sum, output| {
            sum.checked_add(output.value).ok_or(Kcc20Error::InvalidStorageMass)
        })?;
    if transaction.outputs[0].value < entries[0].amount {
        return Err(Kcc20Error::BorrowedOutputKasReduced);
    }

    for _ in 0..12 {
        // No old signature survives a fee iteration. All SIGHASH_ALL
        // signatures must commit to the same final outputs.
        for input in &mut transaction.inputs {
            input.signature_script.clear();
        }

        let leader_signer = borrow_signer.unwrap_or(signer);
        let populated = kaspa_consensus_core::tx::PopulatedTransaction::new(
            &transaction, entries.clone()
        );
        let (leader_script, borrow_witness) = leader_signer
            .sign_kcc20_borrow_input(
                &populated,
                0,
                leader.borrow_scheme,
                &leader.borrow_guard,
                next_borrow_guard,
                next_states,
                &authenticated_programs[0],
            )
            .map_err(|_| Kcc20Error::InvalidWitness)?;
        validate_borrowed_receive(
            leader,
            &next_states[0],
            &borrow_witness,
            transaction.outputs[0].value,
            entries[0].amount,
        )?;
        transaction.inputs[0].signature_script = leader_script;

        // Verify the borrow authorization cryptographically against the
        // exact populated transaction, independently of later VM execution.
        if leader.borrow_scheme == 0x02 {
            verify_kcc20_sighash_all(
                &kaspa_consensus_core::tx::PopulatedTransaction::new(
                    &transaction, entries.clone()
                ),
                0,
                &leader.borrow_guard,
                &borrow_witness[1..66],
            )?;
        } else if leader.borrow_scheme == 0x03 {
            let one_time_pubkey: [u8; 32] = borrow_witness[33..65]
                .try_into().map_err(|_| Kcc20Error::InvalidWitness)?;
            verify_kcc20_sighash_all(
                &kaspa_consensus_core::tx::PopulatedTransaction::new(
                    &transaction, entries.clone()
                ),
                0,
                &one_time_pubkey,
                &borrow_witness[65..130],
            )?;
        }

        // Every remaining token input still proves its own owner authorization.
        for index in 1..token_count {
            let populated = kaspa_consensus_core::tx::PopulatedTransaction::new(
                &transaction, entries.clone()
            );
            let script = signer.sign_kcc20_reference_delegator_input(
                &populated,
                index,
                token_input_states[index].owner_scheme,
                &token_input_states[index].owner,
                &authenticated_programs[index],
            ).map_err(|_| Kcc20Error::InvalidWitness)?;
            transaction.inputs[index].signature_script = script;
        }

        // Ordinary funding inputs are signed by the sender's wallet key.
        for index in token_count..transaction.inputs.len() {
            let populated = kaspa_consensus_core::tx::PopulatedTransaction::new(
                &transaction, entries.clone()
            );
            let script = signer.sign_kcc20_funding_input(&populated, index)
                .map_err(|_| Kcc20Error::InvalidWitness)?;
            transaction.inputs[index].signature_script = script;
        }

        let populated = kaspa_consensus_core::tx::PopulatedTransaction::new(
            &transaction, entries.clone()
        );
        let (mass, _compute_mass, storage_mass, relay_fee) =
            calculate_kcc20_consensus_mass_and_fee(&transaction, &populated, params)?;
        let required_fee = mass.checked_mul(fee_rate_sompi_per_gram)
            .ok_or(Kcc20Error::InvalidStorageMass)?.max(relay_fee);
        let current_fee = input_total.checked_sub(fixed_output_total)
            .and_then(|value| value.checked_sub(transaction.outputs.last()?.value))
            .ok_or(Kcc20Error::InvalidStorageMass)?;

        if current_fee != required_fee {
            let change = input_total.checked_sub(fixed_output_total)
                .and_then(|value| value.checked_sub(required_fee))
                .filter(|value| *value > 0)
                .ok_or(Kcc20Error::InvalidStorageMass)?;
            transaction.outputs.last_mut()
                .ok_or(Kcc20Error::InvalidStorageMass)?.value = change;
            continue;
        }

        transaction.set_storage_mass(storage_mass);
        transaction.finalize();
        let final_populated = kaspa_consensus_core::tx::PopulatedTransaction::new(
            &transaction, entries.clone()
        );
        // Rusty-Kaspa's script engine executes every token, covenant and funding
        // input using the exact node-derived previous-output entries.
        execute_kcc20_transaction_scripts(&final_populated)?;
        return Ok((transaction, required_fee, mass));
    }
    Err(Kcc20Error::InvalidStorageMass)
}

/// Assemble the KCC-20 reference leader unlocking script for the default
/// p2pk-schnorr/v1 normal-transfer path. KCC-20 ABI requires the signature to
/// be inside the single witness byte-array (0x00 || signature), not as a
/// separate stack item.
pub fn build_reference_unlocking_script(
    signature_with_hash_type: &[u8],
    next_states: &[Kcc20State],
    witness_prefix: &[u8],
    program: &[u8],
) -> Result<Vec<u8>> {
    if signature_with_hash_type.len() != 65
        || signature_with_hash_type[64] != 0x01
        || witness_prefix != [0x00]
        || program.len() != REFERENCE_PROGRAM_LENGTH
    {
        return Err(Kcc20Error::InvalidWitness);
    }
    let mut witness = Vec::with_capacity(1 + signature_with_hash_type.len());
    witness.extend_from_slice(witness_prefix);
    witness.extend_from_slice(signature_with_hash_type);
    let arguments = encode_transfer_arguments(next_states, &witness)?;
    let mut script = Vec::with_capacity(arguments.len() + 5 + program.len());
    script.extend_from_slice(&arguments);
    push_minimal(&mut script, program)?;
    Ok(script)
}

/// Build the reference KCC-20 delegator unlocking script:
/// PushMinimal(SIGHASH_ALL signature) || PushExplicit(delegator tag) ||
/// PushMinimal(the exact authenticated redeem program).
pub fn build_reference_delegator_unlocking_script(
    signature_with_hash_type: &[u8],
    program: &[u8],
) -> Result<Vec<u8>> {
    if signature_with_hash_type.len() != 65
        || signature_with_hash_type[64] != 0x01
        || program.len() != REFERENCE_PROGRAM_LENGTH
        || verify_reference_program_bytes(program).is_err()
    {
        return Err(Kcc20Error::InvalidWitness);
    }

    let mut script = Vec::with_capacity(1 + 65 + 5 + program.len());
    push_minimal(&mut script, signature_with_hash_type)?;
    script.push(0x04);
    script.extend_from_slice(&DELEGATOR_TAG);
    push_minimal(&mut script, program)?;
    Ok(script)
}

/// Validate token amount conservation and ordered KIP-20 bindings, then run
/// the actual transaction script engine on all inputs.
pub fn validate_signed_reference_transfer_for_deployment(
    populated: &impl VerifiableTransaction,
    leader_input_index: usize,
    input_states: &[Kcc20State],
    output_states: &[Kcc20State],
    continuation_output_indexes: &[usize],
    deployment: &Kcc20Deployment,
) -> Result<Hash> {
    deployment.validate_transition(input_states, output_states)?;
    let family_id = verify_kip20_family_bindings_for_deployment(
        populated,
        leader_input_index,
        continuation_output_indexes,
        deployment,
    )?;
    if family_id != deployment.covenant_id {
        return Err(Kcc20Error::InvalidCovenantBinding);
    }
    execute_kcc20_transaction_scripts(populated)?;
    Ok(family_id)
}

/// Test-only compatibility wrapper for the old reference-family vectors.
#[cfg(test)]
pub fn validate_signed_reference_transfer(
    populated: &impl VerifiableTransaction,
    leader_input_index: usize,
    input_states: &[Kcc20State],
    output_states: &[Kcc20State],
    continuation_output_indexes: &[usize],
) -> Result<Hash> {
    let deployment = Kcc20Deployment {
        covenant_id: populated.utxo(leader_input_index)
            .and_then(|entry| entry.covenant_id)
            .unwrap_or_default(),
        artifact_digest: [1u8; 32].into(),
        transfer_tag: TRANSFER_TAG,
        delegator_tag: DELEGATOR_TAG,
        max_token_inputs: DEFAULT_MAX_TOKEN_INPUTS,
        max_token_outputs: DEFAULT_MAX_TOKEN_OUTPUTS,
        supported_owner_schemes: vec![0x00, 0x01, 0x02, 0x03, 0x04],
    };
    validate_signed_reference_transfer_for_deployment(
        populated,
        leader_input_index,
        input_states,
        output_states,
        continuation_output_indexes,
        &deployment,
    )
}


/// A selected input and its complete consensus UTXO metadata. The signature
/// script is pre-sized by the caller (empty/placeholder bytes are replaced by
/// the native signer before final mass calculation).
#[derive(Clone, Debug)]
pub struct Kcc20BuildInput {
    pub outpoint: TransactionOutpoint,
    pub entry: UtxoEntry,
    pub sequence: u64,
    pub compute_budget: u16,
    pub signature_script: Vec<u8>,
}

/// Build an unsigned reference-family transfer with token recipient/continuation
/// cells and a plain KAS change output. The token output KAS values are explicit:
/// callers must preserve the guide's cell-storage floors and borrowed-cell rules.
/// The fee loop uses Rusty-Kaspa consensus mass on the populated transaction and
/// repeats until the sender change and relay fee converge.
pub fn assemble_reference_transfer_with_fee(
    inputs: Vec<Kcc20BuildInput>,
    input_states: &[Kcc20State],
    next_states: &[Kcc20State],
    token_output_kas_values: &[u64],
    family_id: Hash,
    change_script: ScriptPublicKey,
    fee_rate_sompi_per_gram: u64,
    params: &kaspa_consensus_core::config::params::Params,
) -> Result<(Transaction, Vec<UtxoEntry>, u64, u64)> {
    if inputs.is_empty() || inputs.len() > DEFAULT_MAX_TOKEN_INPUTS + 8 {
        return Err(Kcc20Error::InvalidInputCount);
    }
    if next_states.is_empty() || next_states.len() > DEFAULT_MAX_TOKEN_OUTPUTS
        || next_states.len() != token_output_kas_values.len()
        || fee_rate_sompi_per_gram == 0
    {
        return Err(Kcc20Error::InvalidOutputCount);
    }
    let family_input_count = inputs.iter().filter(|input| input.entry.covenant_id == Some(family_id)).count();
    if inputs[0].entry.covenant_id != Some(family_id)
        || family_input_count == 0
        || family_input_count != input_states.len()
        || family_input_count > DEFAULT_MAX_TOKEN_INPUTS
        || inputs.iter().take(family_input_count).any(|input| input.entry.covenant_id != Some(family_id))
        || inputs.iter().skip(family_input_count).any(|input| input.entry.covenant_id == Some(family_id))
    {
        return Err(Kcc20Error::InvalidCovenantBinding);
    }
    validate_normal_transition(
        input_states,
        next_states,
        DEFAULT_MAX_TOKEN_INPUTS,
        DEFAULT_MAX_TOKEN_OUTPUTS,
    )?;

    let mut token_kas_total = 0u64;
    for value in token_output_kas_values {
        if *value == 0 { return Err(Kcc20Error::InvalidStorageMass); }
        token_kas_total = token_kas_total.checked_add(*value).ok_or(Kcc20Error::InvalidStorageMass)?;
    }
    let input_total = inputs.iter().try_fold(0u64, |sum, input| {
        sum.checked_add(input.entry.amount).ok_or(Kcc20Error::InvalidStorageMass)
    })?;
    if input_total <= token_kas_total { return Err(Kcc20Error::InvalidStorageMass); }

    let entries: Vec<UtxoEntry> = inputs.iter().map(|i| i.entry.clone()).collect();
    let mut fee = 0u64;
    for _ in 0..8 {
        let change = input_total.checked_sub(token_kas_total)
            .and_then(|v| v.checked_sub(fee))
            .ok_or(Kcc20Error::InvalidStorageMass)?;
        if change == 0 { return Err(Kcc20Error::InvalidStorageMass); }

        let mut tx_inputs = Vec::with_capacity(inputs.len());
        for input in &inputs {
            tx_inputs.push(TransactionInput::new_with_compute_budget(
                input.outpoint,
                input.signature_script.clone(),
                input.sequence,
                input.compute_budget,
            ));
        }
        let mut outputs = Vec::with_capacity(next_states.len() + 1);
        for (state, kas_value) in next_states.iter().zip(token_output_kas_values.iter()) {
            outputs.push(build_reference_continuation_output(
                state, *kas_value, family_id, 0
            )?);
        }
        outputs.push(TransactionOutput::new(change, change_script.clone()));
        let tx = Transaction::new_non_finalized(
            1, tx_inputs, outputs, 0, SUBNETWORK_ID_NATIVE, 0, Vec::new()
        );
        let populated = kaspa_consensus_core::tx::PopulatedTransaction::new(&tx, entries.clone());
        let (mass, _compute_mass, storage_mass, relay_fee) =
            calculate_kcc20_consensus_mass_and_fee(&tx, &populated, params)?;
        tx.set_storage_mass(storage_mass);
        // Keep the transaction non-finalized until every input has its final
        // native-generated unlocking script. The signed finalizer recalculates
        // mass and fees with the actual witnesses before calling finalize().
        let required_fee = mass.checked_mul(fee_rate_sompi_per_gram)
            .ok_or(Kcc20Error::InvalidStorageMass)?
            .max(relay_fee);
        if required_fee == fee {
            return Ok((tx, entries, fee, mass));
        }
        fee = required_fee;
    }
    Err(Kcc20Error::InvalidStorageMass)
}

/// Assemble a borrowed-receive transaction with the leader's allowed token delta.
pub fn assemble_reference_borrow_transfer_with_fee(
    inputs: Vec<Kcc20BuildInput>,
    input_states: &[Kcc20State],
    next_states: &[Kcc20State],
    token_output_kas_values: &[u64],
    family_id: Hash,
    change_script: ScriptPublicKey,
    fee_rate_sompi_per_gram: u64,
    params: &kaspa_consensus_core::config::params::Params,
) -> Result<(Transaction, Vec<UtxoEntry>, u64, u64)> {
    if inputs.is_empty() || inputs.len() > DEFAULT_MAX_TOKEN_INPUTS + 8 {
        return Err(Kcc20Error::InvalidInputCount);
    }
    if next_states.is_empty() || next_states.len() > DEFAULT_MAX_TOKEN_OUTPUTS
        || next_states.len() != token_output_kas_values.len()
        || fee_rate_sompi_per_gram == 0
    {
        return Err(Kcc20Error::InvalidOutputCount);
    }
    let family_input_count = inputs.iter().filter(|input| input.entry.covenant_id == Some(family_id)).count();
    if inputs[0].entry.covenant_id != Some(family_id)
        || family_input_count == 0
        || family_input_count != input_states.len()
        || family_input_count > DEFAULT_MAX_TOKEN_INPUTS
        || inputs.iter().take(family_input_count).any(|input| input.entry.covenant_id != Some(family_id))
        || inputs.iter().skip(family_input_count).any(|input| input.entry.covenant_id == Some(family_id))
    {
        return Err(Kcc20Error::InvalidCovenantBinding);
    }
    validate_borrowed_token_transition(input_states, next_states)?;

    let mut token_kas_total = 0u64;
    for value in token_output_kas_values {
        if *value == 0 { return Err(Kcc20Error::InvalidStorageMass); }
        token_kas_total = token_kas_total.checked_add(*value).ok_or(Kcc20Error::InvalidStorageMass)?;
    }
    let input_total = inputs.iter().try_fold(0u64, |sum, input| {
        sum.checked_add(input.entry.amount).ok_or(Kcc20Error::InvalidStorageMass)
    })?;
    if input_total <= token_kas_total { return Err(Kcc20Error::InvalidStorageMass); }

    let entries: Vec<UtxoEntry> = inputs.iter().map(|i| i.entry.clone()).collect();
    let mut fee = 0u64;
    for _ in 0..8 {
        let change = input_total.checked_sub(token_kas_total)
            .and_then(|v| v.checked_sub(fee))
            .ok_or(Kcc20Error::InvalidStorageMass)?;
        if change == 0 { return Err(Kcc20Error::InvalidStorageMass); }

        let mut tx_inputs = Vec::with_capacity(inputs.len());
        for input in &inputs {
            tx_inputs.push(TransactionInput::new_with_compute_budget(
                input.outpoint,
                input.signature_script.clone(),
                input.sequence,
                input.compute_budget,
            ));
        }
        let mut outputs = Vec::with_capacity(next_states.len() + 1);
        for (state, kas_value) in next_states.iter().zip(token_output_kas_values.iter()) {
            outputs.push(build_reference_continuation_output(
                state, *kas_value, family_id, 0
            )?);
        }
        outputs.push(TransactionOutput::new(change, change_script.clone()));
        let tx = Transaction::new_non_finalized(
            1, tx_inputs, outputs, 0, SUBNETWORK_ID_NATIVE, 0, Vec::new()
        );
        let populated = kaspa_consensus_core::tx::PopulatedTransaction::new(&tx, entries.clone());
        let (mass, _compute_mass, storage_mass, relay_fee) =
            calculate_kcc20_consensus_mass_and_fee(&tx, &populated, params)?;
        tx.set_storage_mass(storage_mass);
        // Keep the transaction non-finalized until every input has its final
        // native-generated unlocking script. The signed finalizer recalculates
        // mass and fees with the actual witnesses before calling finalize().
        let required_fee = mass.checked_mul(fee_rate_sompi_per_gram)
            .ok_or(Kcc20Error::InvalidStorageMass)?
            .max(relay_fee);
        if required_fee == fee {
            return Ok((tx, entries, fee, mass));
        }
        fee = required_fee;
    }
    Err(Kcc20Error::InvalidStorageMass)
}


/// Return the minimum v1 compute-budget field for a measured script-unit count.
/// Rusty-Kaspa defines the free per-input allowance and conversion constants;
/// this helper never silently saturates an unrepresentable budget.
pub fn kcc20_compute_budget_for_script_units(
    measured: kaspa_consensus_core::mass::ScriptUnits,
) -> Result<u16> {
    use kaspa_consensus_core::mass::ComputeBudget;
    ComputeBudget::checked_covering_script_units(measured)
        .map(|budget| budget.value())
        .ok_or(Kcc20Error::InvalidStorageMass)
}
