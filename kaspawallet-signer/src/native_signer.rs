//! Adapter from native session-held Kaspa key material to Rusty-Kaspa's
//! official transaction-generator signer interface.
//!
//! This signer intentionally supports only the exact wallet address bound to
//! the session. It never exports private key bytes to JNI/Kotlin.
use kaspa_addresses::Address;
use kaspa_consensus_core::{sign::sign_with_multiple_v2, tx::SignableTransaction};
use kaspa_wallet_core::{error::Error, tx::SignerT};
use zeroize::{Zeroize, ZeroizeOnDrop, Zeroizing};

#[derive(Zeroize, ZeroizeOnDrop)]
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

        let mut keys = Zeroizing::new(vec![*self.key]);
        sign_with_multiple_v2(transaction, keys.as_slice()).fully_signed().map_err(Error::from)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use kaspa_consensus_core::tx::{SignableTransaction, Transaction};

    #[test]
    fn refuses_empty_address_set() {
        let address = Address::try_from("kaspa:qqz22l98sf8jun72rwh5rqe2tm8lhwtdxdmynrz4ypwak427qed5juktjt7ju").unwrap();
        let signer = NativeKaspaSigner::new(address, [1u8; 32]);
        let transaction = SignableTransaction::from(Transaction::new(0, vec![], vec![], 0, [0u8; 20], 0, vec![]));
        assert!(signer.try_sign(transaction, &[]).is_err());
    }

    #[test]
    fn refuses_foreign_address() {
        let own = Address::try_from("kaspa:qqz22l98sf8jun72rwh5rqe2tm8lhwtdxdmynrz4ypwak427qed5juktjt7ju").unwrap();
        let other = Address::try_from("kaspa:qq366y5g29q58zfq2y5g29q58zfq2y5g29q58zfq2y5g29zfq27w9g4y").unwrap();
        let signer = NativeKaspaSigner::new(own, [1u8; 32]);
        let transaction = SignableTransaction::from(Transaction::new(0, vec![], vec![], 0, [0u8; 20], 0, vec![]));
        assert!(signer.try_sign(transaction, &[other]).is_err());
    }
}
