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
    /// Sign the real transaction SIGHASH_ALL for a reference KCC-20 input and
    /// build its covenant unlocking script without exposing the session key.
    pub fn sign_kcc20_reference_input(
        &self,
        transaction: &impl kaspa_consensus_core::tx::VerifiableTransaction,
        input_index: usize,
        owner_scheme: u8,
        owner: &[u8; 32],
        next_states: &[crate::kcc20::Kcc20State],
        witness: &[u8],
        program: &[u8],
    ) -> Result<Vec<u8>, String> {
        use kaspa_consensus_core::sign::sign_input;
        use kaspa_consensus_core::hashing::sighash_type::SIG_HASH_ALL;
        use secp256k1::Keypair;

        if owner_scheme != 0 {
            return Err("KCC-20 native reference signing currently supports only x-only Schnorr owner scheme 0".into());
        }
        let keypair = Keypair::from_seckey_slice(secp256k1::SECP256K1, self.key.as_ref())
            .map_err(|error| format!("Invalid native signer key: {error}"))?;
        if keypair.public_key().x_only_public_key().0.serialize() != *owner {
            return Err("KCC-20 cell owner does not match this native signer session".into());
        }
        let signature = sign_input(transaction, input_index, self.key.as_ref(), SIG_HASH_ALL);
        crate::kcc20::build_reference_unlocking_script(&signature, next_states, witness, program)
            .map_err(|error| format!("Unable to assemble KCC-20 unlocking script: {error:?}"))
    }
}
