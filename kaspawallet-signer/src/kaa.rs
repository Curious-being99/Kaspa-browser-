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


// -----------------------------------------------------------------------------
// KAA deployment and transition primitives.
//
// These helpers implement the deployment-parameterized parts of the KAA draft.
// They deliberately do not claim to execute KCC-1/KIP-17/KIP-20 scripts or
// validate live covenant lineage. Those checks must be performed against
// authenticated spent UTXOs and Rusty-Kaspa consensus before a transaction is
// eligible for signing or submission.
// -----------------------------------------------------------------------------

/// Deployment-published program template. Prefix and suffix are deployment
/// data; they are never inferred from a token name or compiled-in template.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct KaaProgramTemplate {
    pub prefix: Vec<u8>,
    pub suffix: Vec<u8>,
}

impl KaaProgramTemplate {
    /// Assemble the KAA two-field state layout: push32(field0), push32(field1).
    pub fn assemble(&self, field0: [u8; 32], field1: [u8; 32]) -> Result<Vec<u8>, String> {
        let capacity = self.prefix.len().checked_add(self.suffix.len())
            .and_then(|n| n.checked_add(66))
            .ok_or_else(|| "KAA program length overflow".to_string())?;
        let mut script = Vec::with_capacity(capacity);
        script.extend_from_slice(&self.prefix);
        script.push(32);
        script.extend_from_slice(&field0);
        script.push(32);
        script.extend_from_slice(&field1);
        script.extend_from_slice(&self.suffix);
        Ok(script)
    }
}

/// Parameters and templates published by one KAA deployment. The caller must
/// pin this object to the deployment identity and verify its genesis on-chain.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct KaaDeployment {
    pub network: String,
    pub registry_genesis_txid: [u8; 32],
    pub registry_authorizing_input: u32,
    pub free_template: KaaProgramTemplate,
    pub account_template: KaaProgramTemplate,
    pub receive_template: KaaProgramTemplate,
    pub r_max: u64,
    pub f_max: u64,
    pub max_funding_inputs: usize,
}

impl KaaDeployment {
    pub fn validate_configuration(&self) -> Result<(), String> {
        if self.network.trim().is_empty() {
            return Err("KAA deployment network is missing".into());
        }
        if self.registry_genesis_txid.iter().all(|byte| *byte == 0) {
            return Err("KAA registry genesis transaction ID must be nonzero".into());
        }
        if self.max_funding_inputs == 0 {
            return Err("KAA max_funding_inputs must be positive".into());
        }
        // Distinct suffixes are a necessary (though not by themselves
        // sufficient) check for the draft's disjoint-program requirement.
        if self.free_template.suffix == self.account_template.suffix
            || self.free_template.suffix == self.receive_template.suffix
            || self.account_template.suffix == self.receive_template.suffix
        {
            return Err("KAA deployment templates do not have distinct program suffixes".into());
        }
        Ok(())
    }

    pub fn free_program(&self, a: [u8; 32], b: [u8; 32]) -> Result<Vec<u8>, String> {
        self.free_template.assemble(a, b)
    }

    pub fn account_program(&self, slot: [u8; 32], controller_id: [u8; 32]) -> Result<Vec<u8>, String> {
        self.account_template.assemble(slot, controller_id)
    }

    pub fn receive_program(&self, registry_id: [u8; 32], slot: [u8; 32]) -> Result<Vec<u8>, String> {
        self.receive_template.assemble(registry_id, slot)
    }
}

/// Inclusive KAA free-range interval, encoded as unsigned big-endian bytes.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct KaaRange {
    pub start: [u8; 32],
    pub end: [u8; 32],
}

/// Split a live inclusive interval around a claimed slot. Comparisons cover all
/// 256 bits and arithmetic is performed only after checking the boundary.
pub fn split_free_range(range: KaaRange, slot: [u8; 32]) -> Result<Vec<KaaRange>, String> {
    if range.start > range.end {
        return Err("KAA free range has descending endpoints".into());
    }
    if slot < range.start || slot > range.end {
        return Err("KAA account slot is outside the live free range".into());
    }

    let mut residuals = Vec::with_capacity(2);
    if range.start < slot {
        let mut end = slot;
        let mut borrow = 1u16;
        for byte in end.iter_mut().rev() {
            let value = *byte as u16;
            if value >= borrow {
                *byte = (value - borrow) as u8;
                borrow = 0;
                break;
            }
            *byte = (256 + value - borrow) as u8;
            borrow = 1;
        }
        if borrow != 0 {
            return Err("KAA left range endpoint underflow".into());
        }
        residuals.push(KaaRange { start: range.start, end });
    }

    if slot < range.end {
        let mut start = slot;
        let mut carry = 1u16;
        for byte in start.iter_mut().rev() {
            let value = *byte as u16 + carry;
            *byte = value as u8;
            carry = value >> 8;
            if carry == 0 {
                break;
            }
        }
        if carry != 0 {
            return Err("KAA right range endpoint overflow".into());
        }
        residuals.push(KaaRange { start, end: range.end });
    }
    Ok(residuals)
}

/// Complete input-role result for the opening transaction. The input list
/// includes the range input at position zero.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct KaaFundingLayout {
    pub deposit_input_indices: Vec<usize>,
    pub sponsor_input_index: Option<usize>,
}

/// Apply the KAA last-input sponsor rule using complete script public keys.
pub fn classify_opening_funding_inputs(
    input_script_public_keys: &[Vec<u8>],
    expected_deposit_script_public_key: &[u8],
    max_funding_inputs: usize,
) -> Result<KaaFundingLayout, String> {
    if input_script_public_keys.len() < 2 {
        return Err("KAA opening requires the range input and a deposit or sponsor".into());
    }
    if max_funding_inputs == 0 {
        return Err("KAA max_funding_inputs must be positive".into());
    }

    let last = input_script_public_keys.len() - 1;
    let sponsor = input_script_public_keys[last].as_slice() != expected_deposit_script_public_key;
    let deposit_end = if sponsor { last } else { input_script_public_keys.len() };
    let deposit_count = deposit_end.saturating_sub(1);

    if deposit_count > max_funding_inputs {
        return Err("KAA opening exceeds deployment max_funding_inputs".into());
    }
    if input_script_public_keys[1..deposit_end]
        .iter()
        .any(|script| script.as_slice() != expected_deposit_script_public_key)
    {
        return Err("KAA deposits must be contiguous and match the complete receive script".into());
    }
    if deposit_count == 0 && !sponsor {
        return Err("KAA opening has neither a deposit nor a sponsor".into());
    }

    Ok(KaaFundingLayout {
        deposit_input_indices: (1..deposit_end).collect(),
        sponsor_input_index: sponsor.then_some(last),
    })
}

/// Values for the KAA account-opening economic checks. Every amount is in
/// sompi and must come from authenticated transaction inputs/outputs.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct KaaOpeningValues {
    pub consumed_range: u64,
    pub residual_ranges: Vec<u64>,
    pub deposits: Vec<u64>,
    pub controller_value: u64,
    pub account_value: u64,
    pub sponsor_value: u64,
    pub sponsor_change: u64,
    pub actual_fee: u64,
}

fn checked_sum(values: impl IntoIterator<Item = u64>, label: &str) -> Result<u64, String> {
    values.into_iter().try_fold(0u64, |sum, value| {
        sum.checked_add(value).ok_or_else(|| format!("KAA {label} value overflow"))
    })
}

/// Validate the KAA opening limits from the draft using checked arithmetic.
/// This is an economic validator, not a substitute for covenant execution.
pub fn validate_opening_values(
    deployment: &KaaDeployment,
    values: &KaaOpeningValues,
) -> Result<(), String> {
    deployment.validate_configuration()?;
    if values.sponsor_change > values.sponsor_value {
        return Err("KAA sponsor change exceeds sponsor input value".into());
    }
    if values.sponsor_value == 0 && values.sponsor_change != 0 {
        return Err("KAA sponsor change exists without a sponsor".into());
    }

    let residual_total = checked_sum(values.residual_ranges.iter().copied(), "residual range")?;
    let deposits_total = checked_sum(values.deposits.iter().copied(), "deposit")?;
    let retained_account_controller = values.account_value.checked_add(values.controller_value)
        .ok_or_else(|| "KAA account/controller value overflow".to_string())?;
    let retained_with_ranges = retained_account_controller.checked_add(residual_total)
        .ok_or_else(|| "KAA retained value overflow".to_string())?;

    if residual_total > values.consumed_range
        && residual_total - values.consumed_range > deployment.r_max
    {
        return Err("KAA residual ranges exceed deployment r_max".into());
    }

    let required_from_deposits_and_range =
        deposits_total.saturating_add(values.consumed_range)
            .checked_sub(deployment.f_max)
            .ok_or_else(|| "KAA opening limit arithmetic overflow".to_string())?;
    if retained_with_ranges < required_from_deposits_and_range {
        return Err("KAA opening retains insufficient value relative to deposits and range".into());
    }

    if retained_with_ranges < values.consumed_range.saturating_sub(deployment.f_max) {
        return Err("KAA range covenant minimum retained value is not met".into());
    }

    let sponsor_net = values.sponsor_value - values.sponsor_change;
    let max_fee = deployment.f_max.checked_add(sponsor_net)
        .ok_or_else(|| "KAA maximum fee overflow".to_string())?;
    if values.actual_fee > max_fee {
        return Err("KAA opening fee exceeds deployment limit and net sponsor contribution".into());
    }

    let minimum_account_controller = deposits_total
        .saturating_sub(deployment.f_max)
        .saturating_sub(deployment.r_max);
    if retained_account_controller < minimum_account_controller {
        return Err("KAA account/controller allocation is below the deployment minimum".into());
    }

    let total_inputs = checked_sum(
        values.deposits.iter().copied()
            .chain([values.consumed_range, values.sponsor_value]),
        "input",
    )?;
    let total_outputs = checked_sum(
        values.residual_ranges.iter().copied()
            .chain([values.account_value, values.controller_value, values.sponsor_change]),
        "output",
    )?;
    let computed_fee = total_inputs.checked_sub(total_outputs)
        .ok_or_else(|| "KAA opening outputs exceed authenticated inputs".to_string())?;
    if computed_fee != values.actual_fee {
        return Err("KAA reported opening fee does not equal authenticated input/output difference".into());
    }
    Ok(())
}

/// Verify the complete ordered interval partition required at registry genesis.
/// The caller must separately authenticate the genesis transaction, authorizing
/// input, covenant ID, programs, and actual output values against trusted chain
/// state before accepting this partition as a live registry.
pub fn validate_genesis_partition(ranges: &[KaaRange]) -> Result<(), String> {
    if ranges.is_empty() {
        return Err("KAA registry genesis has no free ranges".into());
    }
    if ranges[0].start != [0u8; 32] {
        return Err("KAA registry genesis partition does not start at zero".into());
    }
    for (index, range) in ranges.iter().enumerate() {
        if range.start > range.end {
            return Err("KAA registry genesis contains a descending range".into());
        }
        if index > 0 {
            let previous = ranges[index - 1];
            if previous.end == [0xff; 32] {
                return Err("KAA registry genesis contains a range after the maximum slot".into());
            }
            let mut expected = previous.end;
            let mut carry = 1u16;
            for byte in expected.iter_mut().rev() {
                let value = *byte as u16 + carry;
                *byte = value as u8;
                carry = value >> 8;
                if carry == 0 { break; }
            }
            if carry != 0 || range.start != expected {
                return Err("KAA registry genesis ranges do not form an exact ordered partition".into());
            }
        }
    }
    if ranges.last().map(|range| range.end) != Some([0xff; 32]) {
        return Err("KAA registry genesis partition does not end at the maximum slot".into());
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;


    fn deployment() -> KaaDeployment {
        KaaDeployment {
            network: "fixture-network".into(),
            registry_genesis_txid: [1u8; 32],
            registry_authorizing_input: 0,
            free_template: KaaProgramTemplate { prefix: vec![], suffix: vec![0xf0] },
            account_template: KaaProgramTemplate { prefix: vec![], suffix: vec![0xa0] },
            receive_template: KaaProgramTemplate { prefix: vec![], suffix: vec![0xc0] },
            r_max: 100_000_000,
            f_max: 1_000_000,
            max_funding_inputs: 16,
        }
    }

    #[test]
    fn kaa_range_splits_match_draft_boundaries_and_full_width_values() {
        let range = KaaRange { start: [0u8; 32], end: [50u8; 32] };
        // Big-endian 256-bit arithmetic: decrementing [30; 32] changes
        // only the least-significant byte, not every byte in the array.
        let mut slot_minus_one = [30u8; 32];
        slot_minus_one[31] = 29;
        let mut slot_plus_one = [30u8; 32];
        slot_plus_one[31] = 31;
        assert_eq!(
            split_free_range(range, [30u8; 32]).unwrap(),
            vec![
                KaaRange { start: [0u8; 32], end: slot_minus_one },
                KaaRange { start: slot_plus_one, end: [50u8; 32] },
            ]
        );
        // Incrementing a big-endian 256-bit value changes the least-
        // significant byte first; [20; 32] + 1 is [..., 20, 21].
        let mut start_plus_one = [20u8; 32];
        start_plus_one[31] = 21;
        assert_eq!(
            split_free_range(KaaRange { start: [20u8; 32], end: [50u8; 32] }, [20u8; 32]).unwrap(),
            vec![KaaRange { start: start_plus_one, end: [50u8; 32] }]
        );
        assert!(split_free_range(range, [51u8; 32]).is_err());
        assert_eq!(
            split_free_range(KaaRange { start: [0xff; 32], end: [0xff; 32] }, [0xff; 32]).unwrap(),
            Vec::<KaaRange>::new()
        );
    }

    #[test]
    fn kaa_templates_are_deployment_supplied_and_state_ordered() {
        let deployment = deployment();
        deployment.validate_configuration().unwrap();
        let script = deployment.receive_program([1u8; 32], [2u8; 32]).unwrap();
        assert_eq!(script.len(), 67);
        assert_eq!(script[0], 32);
        assert_eq!(&script[1..33], &[1u8; 32]);
        assert_eq!(script[33], 32);
        assert_eq!(&script[34..66], &[2u8; 32]);
        assert_eq!(script[66], 0xc0);
    }

    #[test]
    fn kaa_funding_roles_follow_last_input_sponsor_rule() {
        let deposit = vec![0xaa, 0xbb];
        let sponsor = vec![0xcc];
        let layout = classify_opening_funding_inputs(
            &[vec![0x01], deposit.clone(), deposit.clone(), sponsor.clone()],
            &deposit,
            16,
        ).unwrap();
        assert_eq!(layout.deposit_input_indices, vec![1, 2]);
        assert_eq!(layout.sponsor_input_index, Some(3));

        let sponsored_only = classify_opening_funding_inputs(
            &[vec![0x01], sponsor],
            &deposit,
            16,
        ).unwrap();
        assert!(sponsored_only.deposit_input_indices.is_empty());
        assert_eq!(sponsored_only.sponsor_input_index, Some(1));
    }

    #[test]
    fn kaa_opening_economics_match_spec_base_and_reject_fee_overrun() {
        let deployment = deployment();
        let accepted = KaaOpeningValues {
            consumed_range: 100_000_000,
            residual_ranges: vec![75_000_000, 125_000_000],
            deposits: vec![6_000_000_000, 4_000_000_000],
            controller_value: 100_000_000,
            account_value: 9_799_000_000,
            sponsor_value: 0,
            sponsor_change: 0,
            actual_fee: 1_000_000,
        };
        validate_opening_values(&deployment, &accepted).unwrap();
        let mut rejected = accepted;
        rejected.account_value -= 1;
        rejected.actual_fee += 1;
        assert!(validate_opening_values(&deployment, &rejected).is_err());
    }

    #[test]
    fn kaa_genesis_partition_must_cover_entire_256_bit_namespace() {
        validate_genesis_partition(&[
            KaaRange { start: [0u8; 32], end: [0u8; 31].into_iter().chain([0x7f]).collect::<Vec<_>>().try_into().unwrap() },
            KaaRange { start: [0u8; 31].into_iter().chain([0x80]).collect::<Vec<_>>().try_into().unwrap(), end: [0xff; 32] },
        ]).unwrap();
        assert!(validate_genesis_partition(&[
            KaaRange { start: [0u8; 32], end: [1u8; 32] },
        ]).is_err());
    }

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
