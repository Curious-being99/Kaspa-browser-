//! Native ordinary-KAS transfer pipeline backed exclusively by Rusty-Kaspa v2.3.0.
//! RPC notifications and the official UtxoProcessor own UTXO state and coinbase
//! maturity. The official Generator owns selection, mass and fee calculation.
use std::{str::FromStr, sync::{Arc, OnceLock}, time::Duration};

use kaspa_addresses::Address;
use kaspa_rpc_core::api::rpc::RpcApi;
use kaspa_consensus_core::network::NetworkId;
use kaspa_wallet_core::{
    rpc::Rpc,
    tx::{Fees, Generator, GeneratorSettings, PaymentOutput},
    utxo::{UtxoContext, UtxoContextBinding, UtxoProcessor},
};
use kaspa_wrpc_client::{KaspaRpcClient, Resolver, WrpcEncoding, client::ConnectOptions};

use crate::native_signer::NativeKaspaSigner;

static RUNTIME: OnceLock<tokio::runtime::Runtime> = OnceLock::new();

fn runtime() -> Result<&'static tokio::runtime::Runtime, String> {
    if let Some(runtime) = RUNTIME.get() {
        return Ok(runtime);
    }
    let runtime = tokio::runtime::Builder::new_multi_thread()
        .worker_threads(2)
        .enable_all()
        .thread_name("kaspa-wallet-native")
        .build()
        .map_err(|error| format!("Unable to initialize native Kaspa runtime: {error}"))?;
    let _ = RUNTIME.set(runtime);
    RUNTIME.get().ok_or_else(|| "Native Kaspa runtime initialization failed".to_string())
}

/// Create, sign and submit an ordinary KAS transfer. Returns final transaction id,
/// total generator fees and total generator mass.
pub fn generate_and_submit(
    signer: NativeKaspaSigner,
    network_id_text: &str,
    recipient_text: &str,
    amount_sompi: u64,
    fee_rate_sompi_per_gram: f64,
) -> Result<(String, u64, u64), String> {
    if amount_sompi == 0 {
        return Err("Transfer amount must be greater than zero".into());
    }
    if !fee_rate_sompi_per_gram.is_finite() || fee_rate_sompi_per_gram <= 0.0 {
        return Err("Fee rate must be a finite positive number".into());
    }

    let network_id = NetworkId::from_str(network_id_text)
        .map_err(|error| format!("Invalid Kaspa network id: {error}"))?;
    let sender = signer.address().clone();
    let recipient = Address::try_from(recipient_text)
        .map_err(|error| format!("Invalid recipient address: {error}"))?;

    runtime()?.block_on(async move {
        let client = Arc::new(
            KaspaRpcClient::new(
                WrpcEncoding::Borsh,
                None,
                Some(Resolver::default()),
                Some(network_id),
                None,
            )
            .map_err(|error| format!("Unable to create native wRPC client: {error}"))?,
        );

        let connect_result = client
            .connect(Some(ConnectOptions {
                block_async_connect: true,
                connect_timeout: Some(Duration::from_secs(20)),
                ..Default::default()
            }))
            .await;
        if let Err(error) = connect_result {
            let _ = client.disconnect().await;
            return Err(format!("Native wRPC connection failed: {error}"));
        }

        let server_info = match client.get_server_info().await {
            Ok(info) => info,
            Err(error) => {
                let _ = client.disconnect().await;
                return Err(format!("Unable to verify Kaspa node: {error}"));
            }
        };
        if !server_info.is_synced {
            let _ = client.disconnect().await;
            return Err("Kaspa node is not fully synced; refusing to build a spend from stale UTXO state".into());
        }
        if server_info.network_id != network_id {
            let _ = client.disconnect().await;
            return Err("Connected Kaspa node network does not match the selected wallet network".into());
        }

        let rpc = Rpc::new(client.rpc_api(), client.rpc_ctl().clone());
        let processor = UtxoProcessor::new(Some(rpc), Some(network_id), None, None);
        let context = UtxoContext::new(&processor, UtxoContextBinding::default());

        let operation = async {
            processor.start().await.map_err(|error| format!("Unable to start official UtxoProcessor: {error}"))?;
            let daa_score = tokio::time::timeout(Duration::from_secs(30), async {
                loop {
                    if let Some(score) = processor.current_daa_score() {
                        if processor.is_synced() {
                            break score;
                        }
                    }
                    tokio::time::sleep(Duration::from_millis(100)).await;
                }
            })
            .await
            .map_err(|_| "Timed out waiting for the official UtxoProcessor to connect and synchronize".to_string())?;
            context
                .scan_and_register_addresses(vec![sender.clone()], Some(daa_score))
                .await
                .map_err(|error| format!("Official UTXO scan/maturity initialization failed: {error}"))?;

            if context.mature_utxo_size() == 0 {
                return Err("No mature spendable UTXOs are available for this wallet".into());
            }

            let destination = PaymentOutput::new(recipient, amount_sompi).into();
            let settings = GeneratorSettings::try_new_with_context(
                context.clone(),
                None,
                sender.clone(),
                1,
                1,
                destination,
                Some(fee_rate_sompi_per_gram),
                Fees::SenderPays(0),
                None,
                None,
            )
            .map_err(|error| format!("Official transaction generator setup failed: {error}"))?;

            let generator = Generator::try_new(settings, Some(Arc::new(signer)), None)
                .map_err(|error| format!("Official transaction generator initialization failed: {error}"))?;

            let mut final_txid: Option<String> = None;
            let mut total_fees = 0u64;
            let mut total_mass = 0u64;
            let mut generated = 0usize;
            while let Some(pending) = generator
                .generate_transaction()
                .map_err(|error| format!("Official transaction generation failed: {error}"))?
            {
                generated += 1;
                if generated > 128 {
                    return Err("Generator exceeded the safe transaction batch limit".into());
                }
                total_fees = total_fees.checked_add(pending.fees())
                    .ok_or_else(|| "Generator fee total overflow".to_string())?;
                total_mass = total_mass.checked_add(pending.mass())
                    .ok_or_else(|| "Generator mass total overflow".to_string())?;
                let is_final = pending.is_final();
                let txid = pending.id().to_string();

                pending.try_sign()
                    .map_err(|error| format!("Official Generator SignerT signing failed: {error}"))?;
                pending.try_submit(&client.rpc_api()).await
                    .map_err(|error| format!("Native transaction submission failed: {error}"))?;

                if is_final {
                    final_txid = Some(txid);
                }
            }

            let txid = final_txid.ok_or_else(|| {
                "Official Generator produced no final transaction; check mature balance and fee rate".to_string()
            })?;
            Ok((txid, total_fees, total_mass))
        }.await;

        let _ = processor.stop().await;
        let _ = context.clear().await;
        let _ = client.disconnect().await;
        operation
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_zero_amount_before_network_access() {
        let address = Address::try_from("kaspa:qrdqp4ngc5xnggrd6j7j2rl9f6gc8686zdzpgc7vahj0sg4py82svf4dr4c8a").unwrap();
        let signer = NativeKaspaSigner::new(address, [1u8; 32]);
        let result = generate_and_submit(signer, "mainnet", "kaspa:qrdqp4ngc5xnggrd6j7j2rl9f6gc8686zdzpgc7vahj0sg4py82svf4dr4c8a", 0, 1.0);
        assert!(result.unwrap_err().contains("greater than zero"));
    }

    #[test]
    fn rejects_invalid_fee_before_network_access() {
        let address = Address::try_from("kaspa:qrdqp4ngc5xnggrd6j7j2rl9f6gc8686zdzpgc7vahj0sg4py82svf4dr4c8a").unwrap();
        let signer = NativeKaspaSigner::new(address, [1u8; 32]);
        let result = generate_and_submit(signer, "mainnet", "kaspa:qrdqp4ngc5xnggrd6j7j2rl9f6gc8686zdzpgc7vahj0sg4py82svf4dr4c8a", 1, f64::NAN);
        assert!(result.unwrap_err().contains("finite positive"));
    }
}
