//! Adapter from native session-held Kaspa key material to Rusty-Kaspa's
//! official transaction-generator signer interface.
//!
//! This signer intentionally supports only the exact wallet address bound to
//! the session. It never exports private key bytes to JNI/Kotlin.
use kaspa_addresses::Address;
use kaspa_consensus_core::{sign::sign_with_multiple_v2, tx::SignableTransaction};
use kaspa_wallet_core::{error::Error, tx::SignerT};
use zeroize::Zeroizing;

pub struct NativeKaspaSigner {
    address: Address,
    key: Zeroizing<[u8; 32]>,
}

impl NativeKaspaSigner {
    /// Create a signer from a key already held inside the native wallet.
    /// The caller should pass a temporary copy and zeroize its source as well.
    pub fn new(address: Address, key: [u8; 32]) -> Self {
        Self { address, key: Zeroizing::new(key) }
    }

    pub fn address(&self) -> &Address {
        &self.address
    }
}

impl SignerT for NativeKaspaSigner {
    fn try_sign(
        &self,
        transaction: SignableTransaction,
        addresses: &[Address],
    ) -> kaspa_wallet_core::result::Result<SignableTransaction> {
        if addresses.is_empty() || addresses.iter().any(|address| address != &self.address) {
            return Err(Error::Custom(
                "Native signer refused a transaction requesting an address outside this wallet session".into(),
            ));
        }

        let keys = Zeroizing::new(vec![*self.key]);
        sign_with_multiple_v2(transaction, keys.as_slice()).fully_signed().map_err(Error::from)
    }
}



impl NativeKaspaSigner {
    /// KCC-20's keyed PublicKeyHash domain: ASCII `PublicKeyHash` followed by 19 zero bytes.
    fn kcc20_public_key_hash(public_key: &[u8]) -> [u8; 32] {
        let mut domain = [0u8; 32];
        domain[..13].copy_from_slice(b"PublicKeyHash");
        *blake3::keyed_hash(&domain, public_key).as_bytes()
    }

    /// Build the owner authorization required by KCC-20's five owner schemes.
    ///
    /// 0x00: x-only Schnorr public key is the owner.
    /// 0x01: BLAKE3(x-only public key) is the owner; witness is pubkey || Schnorr sig.
    /// 0x02: BLAKE3(compressed SEC1 public key) is the owner; witness is pubkey || ECDSA sig.
    /// 0x03: witness is the input index whose UTXO script is P2SH(owner).
    /// 0x04: empty witness; the transaction must contain an input bound to owner covenant ID.
    fn kcc20_owner_witness(
        &self,
        transaction: &impl kaspa_consensus_core::tx::VerifiableTransaction,
        input_index: usize,
        owner_scheme: u8,
        owner: &[u8; 32],
    ) -> Result<Vec<u8>, String> {
        use kaspa_consensus_core::hashing::{
            sighash::{calc_ecdsa_signature_hash, SigHashReusedValuesUnsync},
            sighash_type::SIG_HASH_ALL,
        };
        use kaspa_consensus_core::sign::sign_input;
        use secp256k1::{Keypair, Message, SecretKey};

        if input_index >= transaction.inputs().len() || transaction.utxo(input_index).is_none() {
            return Err("KCC-20 input is missing its node-verified UTXO entry".into());
        }

        match owner_scheme {
            0x00 | 0x01 => {
                let keypair = Keypair::from_seckey_slice(secp256k1::SECP256K1, &*self.key)
                    .map_err(|error| format!("Invalid native signer key: {error}"))?;
                let xonly = keypair.public_key().x_only_public_key().0.serialize();
                if owner_scheme == 0x00 && xonly != *owner {
                    return Err("KCC-20 P2PK-Schnorr owner does not match this native signer session".into());
                }
                if owner_scheme == 0x01 && Self::kcc20_public_key_hash(&xonly) != *owner {
                    return Err("KCC-20 P2PKH-Schnorr owner hash does not match this native signer session".into());
                }
                // Rusty-Kaspa sign_input returns a script push byte followed by the
                // 65-byte signature payload. KCC-20 embeds only that payload in its
                // witness byte-array, so strip and validate the framing byte.
                let pushed = sign_input(transaction, input_index, &*self.key, SIG_HASH_ALL);
                if pushed.len() != 66 || pushed[0] != 65 || pushed[65] != 0x01 {
                    return Err("Rusty-Kaspa returned a malformed SIGHASH_ALL Schnorr signature".into());
                }
                let signature = &pushed[1..];
                if owner_scheme == 0x00 {
                    Ok(signature.to_vec())
                } else {
                    let mut witness = Vec::with_capacity(97);
                    witness.extend_from_slice(&xonly);
                    witness.extend_from_slice(signature);
                    Ok(witness)
                }
            }
            0x02 => {
                let secret = SecretKey::from_slice(&*self.key)
                    .map_err(|error| format!("Invalid native signer key: {error}"))?;
                let public_key = secret.public_key(secp256k1::SECP256K1).serialize();
                if Self::kcc20_public_key_hash(&public_key) != *owner {
                    return Err("KCC-20 P2PKH-ECDSA owner hash does not match this native signer session".into());
                }
                let reused = SigHashReusedValuesUnsync::new();
                let digest = calc_ecdsa_signature_hash(transaction, input_index, SIG_HASH_ALL, &reused);
                let message = Message::from_digest_slice(digest.as_bytes())
                    .map_err(|error| format!("Invalid KCC-20 ECDSA sighash: {error}"))?;
                let signature = secp256k1::SECP256K1.sign_ecdsa(&message, &secret).serialize_compact();
                let mut witness = Vec::with_capacity(98);
                witness.extend_from_slice(&public_key);
                witness.extend_from_slice(&signature);
                witness.push(0x01);
                Ok(witness)
            }
            0x03 => {
                // Argent's ScriptPubKeyP2SH(owner) is OP_BLAKE3 <32-byte
                // redeem hash> OP_EQUAL. The contract reads this input's exact
                // scriptPubKey at the supplied one-byte index.
                let mut expected_script = Vec::with_capacity(35);
                expected_script.extend_from_slice(&[0xaa, 0x20]);
                expected_script.extend_from_slice(owner);
                expected_script.push(0x87);
                let authority = (0..transaction.inputs().len())
                    .find(|index| transaction.utxo(*index).is_some_and(|entry| {
                        entry.script_public_key.version() == 0
                            && entry.script_public_key.script() == expected_script.as_slice()
                    }))
                    .ok_or_else(|| "KCC-20 P2SH owner has no matching authority input in this transaction".to_string())?;
                if authority > u8::MAX as usize {
                    return Err("KCC-20 P2SH authority input index exceeds one-byte ABI".into());
                }
                Ok(vec![authority as u8])
            }
            0x04 => {
                // Covenant-ID ownership is authorized by the presence of an input
                // from that covenant family; no user signature belongs in witness.
                let found = (0..transaction.inputs().len()).any(|index| {
                    transaction.utxo(index)
                        .and_then(|entry| entry.covenant_id)
                        .is_some_and(|covenant_id| covenant_id.as_bytes() == *owner)
                });
                if !found {
                    return Err("KCC-20 covenant-ID owner has no matching covenant input".into());
                }
                Ok(Vec::new())
            }
            other => Err(format!("Unsupported KCC-20 owner scheme: 0x{other:02x}")),
        }
    }

    /// Sign a KCC-20 leader input and construct its canonical transfer unlocking script.
    pub fn sign_kcc20_reference_input(
        &self,
        transaction: &impl kaspa_consensus_core::tx::VerifiableTransaction,
        input_index: usize,
        owner_scheme: u8,
        owner: &[u8; 32],
        next_states: &[crate::kcc20::Kcc20State],
        _witness_prefix: &[u8],
        program: &[u8],
    ) -> Result<Vec<u8>, String> {
        if crate::kcc20::verify_reference_program_bytes(program).is_err() {
            return Err("KCC-20 leader redeem program is not an authenticated reference program".into());
        }
        let owner_witness = self.kcc20_owner_witness(transaction, input_index, owner_scheme, owner)?;
        let mut transfer_witness = Vec::with_capacity(owner_witness.len() + 1);
        transfer_witness.push(0x00); // PATH_NORMAL
        transfer_witness.extend_from_slice(&owner_witness);
        let arguments = crate::kcc20::encode_transfer_arguments(next_states, &transfer_witness)
            .map_err(|error| format!("Unable to encode KCC-20 transfer arguments: {error:?}"))?;
        let mut script = arguments;
        crate::kcc20::push_minimal(&mut script, program)
            .map_err(|error| format!("Unable to append KCC-20 leader program: {error:?}"))?;
        Ok(script)
    }

    /// Sign the KCC-20 borrowed-receive path (PATH_BORROW = 0x01).
    ///
    /// The caller must pass the borrow policy decoded from the authenticated
    /// leader state. Hash-chain callers also supply the next guard; it is
    /// committed in the witness and checked against the current guard here.
    pub fn sign_kcc20_borrow_input(
        &self,
        transaction: &impl kaspa_consensus_core::tx::VerifiableTransaction,
        input_index: usize,
        borrow_scheme: u8,
        borrow_guard: &[u8; 32],
        next_borrow_guard: Option<&[u8; 32]>,
        next_states: &[crate::kcc20::Kcc20State],
        program: &[u8],
    ) -> Result<Vec<u8>, String> {
        use kaspa_consensus_core::sign::sign_input;
        use kaspa_consensus_core::hashing::sighash_type::SIG_HASH_ALL;
        use secp256k1::Keypair;

        if input_index >= transaction.inputs().len() || transaction.utxo(input_index).is_none() {
            return Err("KCC-20 borrow leader input is missing its node-verified UTXO entry".into());
        }
        if crate::kcc20::verify_reference_program_bytes(program).is_err() {
            return Err("KCC-20 borrow leader program is not authenticated".into());
        }

        let mut borrow_witness = Vec::new();
        match borrow_scheme {
            0x00 => return Err("KCC-20 borrow authorization is disabled by this token state".into()),
            0x01 => {
                // Amount-threshold borrowing requires an empty borrow witness.
                if next_borrow_guard.is_some() {
                    return Err("Amount-threshold borrow must not change the borrow guard".into());
                }
            }
            0x02 => {
                if next_borrow_guard.is_some() {
                    return Err("Schnorr-signature borrow does not accept a replacement guard".into());
                }
                let keypair = Keypair::from_seckey_slice(secp256k1::SECP256K1, &*self.key)
                    .map_err(|error| format!("Invalid native borrow signer key: {error}"))?;
                let xonly = keypair.public_key().x_only_public_key().0.serialize();
                if xonly != *borrow_guard {
                    return Err("KCC-20 borrow Schnorr key does not match the state borrow guard".into());
                }
                let pushed = sign_input(transaction, input_index, &*self.key, SIG_HASH_ALL);
                if pushed.len() != 66 || pushed[0] != 65 || pushed[65] != 0x01 {
                    return Err("Rusty-Kaspa returned a malformed borrow SIGHASH_ALL signature".into());
                }
                borrow_witness.extend_from_slice(&pushed[1..]);
            }
            0x03 => {
                let next_guard = next_borrow_guard.ok_or_else(|| {
                    "Hash-chain borrowing requires the next borrow guard".to_string()
                })?;
                let keypair = Keypair::from_seckey_slice(secp256k1::SECP256K1, &*self.key)
                    .map_err(|error| format!("Invalid native hash-chain key: {error}"))?;
                let current_key = keypair.public_key().x_only_public_key().0.serialize();
                let mut preimage = Vec::with_capacity(64);
                preimage.extend_from_slice(next_guard);
                preimage.extend_from_slice(&current_key);
                if blake3::hash(&preimage).as_bytes() != borrow_guard {
                    return Err("KCC-20 hash-chain key/next-guard pair does not match the current borrow guard".into());
                }
                let pushed = sign_input(transaction, input_index, &*self.key, SIG_HASH_ALL);
                if pushed.len() != 66 || pushed[0] != 65 || pushed[65] != 0x01 {
                    return Err("Rusty-Kaspa returned a malformed hash-chain SIGHASH_ALL signature".into());
                }
                borrow_witness.reserve(129);
                borrow_witness.extend_from_slice(next_guard);
                borrow_witness.extend_from_slice(&current_key);
                borrow_witness.extend_from_slice(&pushed[1..]);
            }
            other => return Err(format!("Unsupported KCC-20 borrow scheme: 0x{other:02x}")),
        }

        // transfer() expects PATH_BORROW followed by the borrow-scheme witness.
        let mut transfer_witness = Vec::with_capacity(1 + borrow_witness.len());
        transfer_witness.push(0x01);
        transfer_witness.extend_from_slice(&borrow_witness);
        let arguments = crate::kcc20::encode_transfer_arguments(next_states, &transfer_witness)
            .map_err(|error| format!("Unable to encode KCC-20 borrow transfer arguments: {error:?}"))?;
        let mut script = arguments;
        crate::kcc20::push_minimal(&mut script, program)
            .map_err(|error| format!("Unable to append KCC-20 borrow leader program: {error:?}"))?;
        Ok(script)
    }

    /// Build the borrow-path transfer unlocking script from a sighash produced
    /// by the native transaction builder. This is the JNI-facing path used after
    /// the unsigned transaction and all outputs are fixed.
    pub fn sign_kcc20_borrow_sighash(
        &self,
        sighash: &[u8; 32],
        borrow_scheme: u8,
        borrow_guard: &[u8; 32],
        next_borrow_guard: Option<&[u8; 32]>,
        next_states: &[crate::kcc20::Kcc20State],
        program: &[u8],
    ) -> Result<Vec<u8>, String> {
        use secp256k1::{Keypair, Message};
        if crate::kcc20::verify_reference_program_bytes(program).is_err() {
            return Err("KCC-20 borrow program is not authenticated".into());
        }
        let mut borrow_witness = Vec::new();
        match borrow_scheme {
            0x00 => return Err("KCC-20 borrowing is disabled".into()),
            0x01 => {
                if next_borrow_guard.is_some() {
                    return Err("Amount-threshold borrow cannot replace its guard".into());
                }
            }
            0x02 => {
                if next_borrow_guard.is_some() {
                    return Err("Schnorr borrow cannot replace its guard".into());
                }
                let keypair = Keypair::from_seckey_slice(secp256k1::SECP256K1, &*self.key)
                    .map_err(|error| format!("Invalid native borrow key: {error}"))?;
                let public_key = keypair.public_key().x_only_public_key().0.serialize();
                if public_key != *borrow_guard {
                    return Err("Borrow signing key does not match the authenticated borrow guard".into());
                }
                let message = Message::from_digest_slice(sighash)
                    .map_err(|error| format!("Invalid native KCC-20 sighash: {error}"))?;
                let mut signature = secp256k1::SECP256K1.sign_schnorr(&message, &keypair).as_ref().to_vec();
                signature.push(0x01);
                borrow_witness = signature;
            }
            0x03 => {
                let next_guard = next_borrow_guard.ok_or_else(|| "Hash-chain borrow requires next guard".to_string())?;
                let keypair = Keypair::from_seckey_slice(secp256k1::SECP256K1, &*self.key)
                    .map_err(|error| format!("Invalid native hash-chain key: {error}"))?;
                let current_key = keypair.public_key().x_only_public_key().0.serialize();
                let mut preimage = Vec::with_capacity(64);
                preimage.extend_from_slice(next_guard);
                preimage.extend_from_slice(&current_key);
                if blake3::hash(&preimage).as_bytes() != borrow_guard {
                    return Err("Hash-chain key and next guard do not match current borrow guard".into());
                }
                let message = Message::from_digest_slice(sighash)
                    .map_err(|error| format!("Invalid native KCC-20 sighash: {error}"))?;
                borrow_witness.reserve(129);
                borrow_witness.extend_from_slice(next_guard);
                borrow_witness.extend_from_slice(&current_key);
                borrow_witness.extend_from_slice(secp256k1::SECP256K1.sign_schnorr(&message, &keypair).as_ref());
                borrow_witness.push(0x01);
            }
            other => return Err(format!("Unsupported KCC-20 borrow scheme: 0x{other:02x}")),
        }
        let mut transfer_witness = Vec::with_capacity(1 + borrow_witness.len());
        transfer_witness.push(0x01); // PATH_BORROW
        transfer_witness.extend_from_slice(&borrow_witness);
        let mut script = crate::kcc20::encode_transfer_arguments(next_states, &transfer_witness)
            .map_err(|error| format!("Unable to encode borrow transfer arguments: {error:?}"))?;
        crate::kcc20::push_minimal(&mut script, program)
            .map_err(|error| format!("Unable to append borrow program: {error:?}"))?;
        Ok(script)
    }

    /// Authorize a KCC-20 delegator input under any supported owner scheme.
    pub fn sign_kcc20_reference_delegator_input(
        &self,
        transaction: &impl kaspa_consensus_core::tx::VerifiableTransaction,
        input_index: usize,
        owner_scheme: u8,
        owner: &[u8; 32],
        program: &[u8],
    ) -> Result<Vec<u8>, String> {
        if crate::kcc20::verify_reference_program_bytes(program).is_err() {
            return Err("KCC-20 delegator redeem program is not an authenticated reference program".into());
        }
        let witness = self.kcc20_owner_witness(transaction, input_index, owner_scheme, owner)?;
        let mut script = Vec::with_capacity(witness.len() + program.len() + 16);
        crate::kcc20::push_minimal(&mut script, &witness)
            .map_err(|error| format!("Unable to encode KCC-20 delegator witness: {error:?}"))?;
        script.push(0x04);
        script.extend_from_slice(&crate::kcc20::DELEGATOR_TAG);
        crate::kcc20::push_minimal(&mut script, program)
            .map_err(|error| format!("Unable to append KCC-20 delegator program: {error:?}"))?;
        Ok(script)
    }
}

#[cfg(test)]
mod kcc20_authorization_tests {
    use super::NativeKaspaSigner;

    #[test]
    fn public_key_hash_uses_contract_domain_key() {
        let mut key = [0u8; 32];
        key[..13].copy_from_slice(b"PublicKeyHash");
        let public_key = [0x42u8; 32];
        let expected = *blake3::keyed_hash(&key, &public_key).as_bytes();
        assert_eq!(NativeKaspaSigner::kcc20_public_key_hash(&public_key), expected);
    }

    #[test]
    fn public_key_hash_is_not_plain_blake3() {
        let public_key = [0x24u8; 33];
        assert_ne!(
            NativeKaspaSigner::kcc20_public_key_hash(&public_key),
            *blake3::hash(&public_key).as_bytes()
        );
    }
}
