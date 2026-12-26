//! Native ordinary-KAS transfer pipeline backed exclusively by Rusty-Kaspa v2.3.0.
//! RPC notifications and the official UtxoProcessor own UTXO state and coinbase
//! maturity. The official Generator owns selection, mass and fee calculation.
use std::{collections::HashMap, str::FromStr, sync::{Arc, Mutex, OnceLock, atomic::{AtomicU64, Ordering}}, time::Duration};

use kaspa_addresses::Address;
use kaspa_consensus_core::network::NetworkId;
use kaspa_consensus_core::utxo::utxo_entry::UtxoEntry;
use kaspa_rpc_core::RpcTransaction;
use kaspa_wallet_core::{
    rpc::{Rpc, RpcApi},
    tx::{Fees, Generator, GeneratorSettings, PaymentDestination, PaymentOutput, PendingTransaction},
    utxo::{
        Maturity, NetworkParams, UtxoContext, UtxoContextBinding, UtxoEntryReference,
        UtxoEntryReferenceExtension, UtxoProcessor,
    },
};
use kaspa_consensus_client::{UtxoEntry as RestUtxoEntry, UtxoEntryReference as RestUtxoEntryReference};
use kaspa_wrpc_client::{client::{ConnectOptions, ConnectStrategy, KaspaRpcClient}, Resolver, WrpcEncoding};

use crate::native_signer::NativeKaspaSigner;

static RUNTIME: OnceLock<tokio::runtime::Runtime> = OnceLock::new();
static REST_CLIENT: OnceLock<reqwest::Client> = OnceLock::new();

fn rest_client() -> Result<&'static reqwest::Client, String> {
    if let Some(client) = REST_CLIENT.get() { return Ok(client); }
    let client = reqwest::Client::builder()
        .connect_timeout(Duration::from_secs(5))
        .timeout(Duration::from_secs(10))
        .pool_max_idle_per_host(4)
        .build()
        .map_err(|error| format!("Unable to initialize Kaspa REST client: {error}"))?;
    let _ = REST_CLIENT.set(client);
    REST_CLIENT.get().ok_or_else(|| "Kaspa REST client initialization failed".to_string())
}

/// Convert Rusty-Kaspa RPC transaction JSON into the public REST API's
/// SubmitTxModel shape. RpcTransaction serializes output script public keys as
/// a flat hex string, while REST requires { version, scriptPublicKey }.
fn normalize_rest_transaction(tx: &mut serde_json::Value) -> Result<(), String> {
    let object = tx.as_object_mut()
        .ok_or_else(|| "Serialized Kaspa transaction is not a JSON object".to_string())?;
    if let Some(outputs) = object.get_mut("outputs").and_then(serde_json::Value::as_array_mut) {
        for (index, output) in outputs.iter_mut().enumerate() {
            let fields = output.as_object_mut()
                .ok_or_else(|| format!("Transaction output {index} is not a JSON object"))?;
            if let Some(script_value) = fields.get("scriptPublicKey").cloned() {
                let normalized = if let Some(encoded_script) = script_value.as_str() {
                    // Rusty-Kaspa ScriptPublicKey's JSON string representation is
                    // version (u16 little-endian) followed by the raw script bytes.
                    // REST SubmitTxModel expects the version as a separate field and
                    // only the raw script in scriptPublicKey. Leaving the 0000 prefix
                    // in place turns a valid P2PK script into a non-standard script.
                    let clean = encoded_script.trim().trim_start_matches("0x");
                    if clean.len() < 4 || clean.len() % 2 != 0 || !clean.bytes().all(|b| b.is_ascii_hexdigit()) {
                        return Err(format!("Transaction output {index} has malformed flat scriptPublicKey hex"));
                    }
                    let encoded_version = u16::from_le_bytes([
                        u8::from_str_radix(&clean[0..2], 16).map_err(|_| format!("Transaction output {index} has invalid script version"))?,
                        u8::from_str_radix(&clean[2..4], 16).map_err(|_| format!("Transaction output {index} has invalid script version"))?,
                    ]) as u64;
                    let explicit_version = fields.get("scriptPublicKeyVersion")
                        .or_else(|| fields.get("script_public_key_version"))
                        .or_else(|| fields.get("version"))
                        .and_then(serde_json::Value::as_u64);
                    let version = explicit_version.unwrap_or(encoded_version);
                    let script = if explicit_version.is_some() { clean } else { &clean[4..] };
                    serde_json::json!({ "version": version, "scriptPublicKey": script })
                } else if let Some(script_object) = script_value.as_object() {
                    let version = script_object.get("version")
                        .and_then(serde_json::Value::as_u64)
                        .or_else(|| fields.get("scriptPublicKeyVersion").and_then(serde_json::Value::as_u64))
                        .unwrap_or(0);
                    let script = script_object.get("scriptPublicKey")
                        .or_else(|| script_object.get("script"))
                        .and_then(serde_json::Value::as_str)
                        .ok_or_else(|| format!("Transaction output {index} has no script hex"))?;
                    serde_json::json!({ "version": version, "scriptPublicKey": script })
                } else {
                    return Err(format!("Transaction output {index} has an invalid scriptPublicKey"));
                };
                fields.insert("scriptPublicKey".to_string(), normalized);
            } else {
                return Err(format!("Transaction output {index} is missing scriptPublicKey"));
            }
            if let Some(value) = fields.remove("value") {
                fields.insert("amount".to_string(), value);
            }
            fields.remove("verboseData");
        }
    } else {
        return Err("Serialized Kaspa transaction is missing outputs".to_string());
    }
    object.remove("verboseData");
    object.remove("mass");
    object.remove("storageMass");
    Ok(())
}

#[cfg(test)]
mod rest_transaction_tests {
    use super::normalize_rest_transaction;
    use serde_json::json;

    #[test]
    fn normalizes_flat_rpc_output_script_public_key_for_rest() {
        let mut tx = json!({
            "version": 0,
            "outputs": [{
                "value": 123456,
                "scriptPublicKey": "20abcdefac",
                "scriptPublicKeyVersion": 0,
                "verboseData": {"ignored": true}
            }],
            "mass": 99,
            "storageMass": 10,
            "verboseData": {"ignored": true}
        });
        normalize_rest_transaction(&mut tx).unwrap();
        assert_eq!(tx["outputs"][0]["amount"], 123456);
        assert_eq!(tx["outputs"][0]["scriptPublicKey"]["version"], 0);
        assert_eq!(tx["outputs"][0]["scriptPublicKey"]["scriptPublicKey"], "20abcdefac");
        assert!(tx["outputs"][0].get("value").is_none());
        assert!(tx["mass"].is_null());
    }

    #[test]
    fn strips_little_endian_version_prefix_from_rpc_script_hex() {
        let mut tx = json!({"outputs": [{"value": 1, "scriptPublicKey": "000020abcdefac"}]});
        normalize_rest_transaction(&mut tx).unwrap();
        assert_eq!(tx["outputs"][0]["scriptPublicKey"]["version"], 0);
        assert_eq!(tx["outputs"][0]["scriptPublicKey"]["scriptPublicKey"], "20abcdefac");
    }

    #[test]
    fn decodes_nonzero_little_endian_script_version() {
        let mut tx = json!({"outputs": [{"value": 1, "scriptPublicKey": "020021abcdefac"}]});
        normalize_rest_transaction(&mut tx).unwrap();
        assert_eq!(tx["outputs"][0]["scriptPublicKey"]["version"], 2);
        assert_eq!(tx["outputs"][0]["scriptPublicKey"]["scriptPublicKey"], "21abcdefac");
    }

    #[test]
    fn preserves_nested_script_public_key_and_version() {
        let mut tx = json!({"outputs": [{"amount": 1, "scriptPublicKey": {"version": 2, "scriptPublicKey": "abcd"}}]});
        normalize_rest_transaction(&mut tx).unwrap();
        assert_eq!(tx["outputs"][0]["scriptPublicKey"]["version"], 2);
        assert_eq!(tx["outputs"][0]["scriptPublicKey"]["scriptPublicKey"], "abcd");
    }
}

/// Resolve the official REST base for every supported production/test network.
fn rest_base(network_id: NetworkId) -> Result<&'static str, String> {
    match network_id.to_string().to_ascii_lowercase().as_str() {
        "mainnet" => Ok("https://api.kaspa.org"),
        "testnet-10" => Ok("https://api-tn10.kaspa.org"),
        "testnet-11" => Ok("https://api-tn11.kaspa.org"),
        other => Err(format!("No official Kaspa REST endpoint is configured for {other}")),
    }
}

/// Fetch the live virtual DAA score and address UTXOs from the selected REST API.
/// No node resolver, websocket or wRPC connection is created.
async fn fetch_rest_wallet_snapshot(
    network_id: NetworkId,
    address: &Address,
) -> Result<(u64, Vec<RestUtxoEntryReference>), String> {
    let base = rest_base(network_id)?;
    let client = rest_client()?;

    let dag_response = client.get(format!("{base}/info/blockdag")).send().await
        .map_err(|error| format!("Kaspa REST DAA request failed: {error}"))?;
    let dag_status = dag_response.status();
    let dag_body = dag_response.text().await
        .map_err(|error| format!("Unable to read Kaspa REST DAA response: {error}"))?;
    if !dag_status.is_success() {
        return Err(format!("Kaspa REST DAA endpoint returned HTTP {dag_status}: {dag_body}"));
    }
    let dag: serde_json::Value = serde_json::from_str(&dag_body)
        .map_err(|error| format!("Kaspa REST returned invalid BlockDAG JSON: {error}"))?;
    if let Some(name) = dag.get("networkName").and_then(serde_json::Value::as_str) {
        let name = name.to_ascii_lowercase();
        let expected = if network_id.to_string().eq_ignore_ascii_case("mainnet") { "mainnet" } else { "testnet" };
        if !name.contains(expected) {
            return Err(format!("Kaspa REST endpoint network mismatch: expected {expected}, received {name}"));
        }
    }
    let daa_score = dag.get("virtualDaaScore")
        .or_else(|| dag.get("virtual_daa_score"))
        .and_then(|value| value.as_u64().or_else(|| value.as_str()?.parse::<u64>().ok()))
        .filter(|score| *score > 0)
        .ok_or_else(|| "Kaspa REST BlockDAG response has no valid virtual DAA score".to_string())?;

    let utxo_response = client.get(format!("{base}/addresses/{address}/utxos")).send().await
        .map_err(|error| format!("Kaspa REST UTXO request failed: {error}"))?;
    let utxo_status = utxo_response.status();
    let utxo_body = utxo_response.text().await
        .map_err(|error| format!("Unable to read Kaspa REST UTXO response: {error}"))?;
    if !utxo_status.is_success() {
        return Err(format!("Kaspa REST UTXO endpoint returned HTTP {utxo_status}: {utxo_body}"));
    }
    let rows: Vec<serde_json::Value> = serde_json::from_str(&utxo_body)
        .map_err(|error| format!("Kaspa REST returned invalid UTXO JSON: {error}"))?;
    let mut entries = Vec::with_capacity(rows.len());
    for (index, row) in rows.into_iter().enumerate() {
        let mut entry = row.get("utxoEntry").or_else(|| row.get("utxo_entry"))
            .cloned().ok_or_else(|| format!("REST UTXO row {index} is missing utxoEntry"))?;
        let object = entry.as_object_mut()
            .ok_or_else(|| format!("REST UTXO row {index} has a malformed entry"))?;
        if !object.contains_key("outpoint") {
            let outpoint = row.get("outpoint")
                .cloned().ok_or_else(|| format!("REST UTXO row {index} is missing outpoint"))?;
            object.insert("outpoint".to_string(), outpoint);
        }
        if !object.contains_key("address") {
            if let Some(owner) = row.get("address") {
                object.insert("address".to_string(), owner.clone());
            }
        }
        if !object.contains_key("covenantId") {
            if let Some(covenant) = row.get("covenantId").or_else(|| row.get("covenant_id")) {
                object.insert("covenantId".to_string(), covenant.clone());
            }
        }
        let parsed: RestUtxoEntry = serde_json::from_value(entry)
            .map_err(|error| format!("Unable to decode REST UTXO row {index}: {error}"))?;
        entries.push(RestUtxoEntryReference::from(parsed));
    }
    Ok((daa_score, entries))
}

/// Submit an already-signed native transaction through the selected network's
/// official Kaspa REST API. This is the sole broadcast transport: there is no
/// wRPC retry or fallback. The REST response transactionId must match the
/// locally computed consensus transaction ID before success is returned.
async fn submit_signed_transaction_rest(
    network_id: NetworkId,
    transaction: RpcTransaction,
    expected_txid: &str,
) -> Result<String, String> {
    let base = match network_id.to_string().to_ascii_lowercase().as_str() {
        "mainnet" => "https://api.kaspa.org",
        "testnet-10" => "https://api-tn10.kaspa.org",
        "testnet-11" => "https://api-tn11.kaspa.org",
        other => return Err(format!("No official Kaspa REST broadcast endpoint is configured for {other}")),
    };
    let mut tx = serde_json::to_value(transaction)
        .map_err(|error| format!("Unable to serialize signed Kaspa transaction for REST: {error}"))?;
    normalize_rest_transaction(&mut tx)?;
    let client = rest_client()?;
    let response = client.post(format!("{base}/transactions"))
        .json(&serde_json::json!({"transaction": tx, "allowOrphan": false}))
        .send().await
        .map_err(|error| format!("Kaspa REST transaction submission failed: {error}"))?;
    let status = response.status();
    let body = response.text().await
        .map_err(|error| format!("Unable to read Kaspa REST submission response: {error}"))?;
    if !status.is_success() {
        return Err(format!("Kaspa REST node rejected transaction (HTTP {status}): {body}"));
    }
    let parsed: serde_json::Value = serde_json::from_str(&body)
        .map_err(|error| format!("Kaspa REST returned invalid submission JSON: {error}; body: {body}"))?;
    if let Some(error) = parsed.get("error").and_then(serde_json::Value::as_str).filter(|s| !s.is_empty()) {
        return Err(format!("Kaspa REST node rejected transaction: {error}"));
    }
    let accepted_txid = parsed.get("transactionId").and_then(serde_json::Value::as_str)
        .ok_or_else(|| format!("Kaspa REST returned success without transactionId: {body}"))?;
    if !accepted_txid.eq_ignore_ascii_case(expected_txid) {
        return Err(format!("Kaspa REST returned transaction ID {accepted_txid}, expected {expected_txid}"));
    }
    // Return as soon as the REST endpoint confirms submission and the
    // transaction ID matches the locally computed consensus ID. The Android
    // service already verifies DAG acceptance asynchronously through the same
    // REST /transactions/acceptance endpoint. Polling here as well duplicated
    // up to ten seconds of network waits before the UI could show the txid.
    Ok(accepted_txid.to_string())
}


struct NativeWalletSession {
    client: Arc<KaspaRpcClient>,
    processor: UtxoProcessor,
    context: UtxoContext,
}

// Keep one synchronized node/UTXO session per network + sender address. A fresh
// wRPC resolver, websocket handshake and UtxoProcessor startup on every send was
// the dominant avoidable delay visible in the device recording. Address-scoped
// contexts prevent one wallet account from ever selecting another account's UTXOs.
static WALLET_SESSIONS: OnceLock<
    tokio::sync::Mutex<HashMap<String, Arc<tokio::sync::Mutex<NativeWalletSession>>>>
> = OnceLock::new();

async fn wallet_session(
    network_id: NetworkId,
    sender: &Address,
) -> Result<Arc<tokio::sync::Mutex<NativeWalletSession>>, String> {
    let key = format!("{}:{}", network_id, sender);
    let sessions = WALLET_SESSIONS.get_or_init(|| tokio::sync::Mutex::new(HashMap::new()));
    let mut sessions = sessions.lock().await;

    if let Some(existing) = sessions.get(&key).cloned() {
        let healthy = existing.lock().await.processor.is_synced();
        if healthy {
            return Ok(existing);
        }
        // Drop a disconnected/stale session and establish a fresh synchronized
        // session. Never reuse its stale UTXO snapshot.
        sessions.remove(&key);
    }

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
    connect_public_kaspa(&client, network_id, "ordinary KAS transfer").await?;

    let rpc = Rpc::new(client.rpc_api(), client.rpc_ctl().clone());
    let processor = UtxoProcessor::new(Some(rpc), Some(network_id), None, None);
    processor.start().await
        .map_err(|error| format!("Unable to start official UtxoProcessor: {error}"))?;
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

    let context = UtxoContext::new(&processor, UtxoContextBinding::default());
    context.scan_and_register_addresses(vec![sender.clone()], Some(daa_score)).await
        .map_err(|error| format!("Official UTXO scan/maturity initialization failed: {error}"))?;

    let session = Arc::new(tokio::sync::Mutex::new(NativeWalletSession {
        client,
        processor,
        context,
    }));
    sessions.insert(key, session.clone());
    Ok(session)
}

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


/// Resolve a fresh public wRPC endpoint for the selected network and connect
/// directly to that endpoint. This avoids repeatedly asking the client to reuse
/// a failed resolver selection while retaining the official Rusty-Kaspa RPC path.
async fn connect_public_kaspa(
    client: &KaspaRpcClient,
    expected_network: NetworkId,
    operation: &str,
) -> Result<(), String> {
    const ATTEMPTS: u32 = 4;
    let mut last_error = String::from("public resolver returned no usable node");

    for attempt in 1..=ATTEMPTS {
        let endpoint = match Resolver::default()
            .get_url(WrpcEncoding::Borsh, expected_network)
            .await
        {
            Ok(url) if url.starts_with("ws://") || url.starts_with("wss://") => url,
            Ok(url) => {
                last_error = format!("resolver returned an unsupported wRPC URL: {url}");
                if attempt < ATTEMPTS {
                    tokio::time::sleep(Duration::from_millis(400 * u64::from(attempt))).await;
                }
                continue;
            }
            Err(error) => {
                last_error = format!("Kaspa public resolver failed: {error}");
                if attempt < ATTEMPTS {
                    tokio::time::sleep(Duration::from_millis(400 * u64::from(attempt))).await;
                }
                continue;
            }
        };

        let result = tokio::time::timeout(
            Duration::from_secs(25),
            client.connect(Some(ConnectOptions {
                url: Some(endpoint.clone()),
                block_async_connect: true,
                connect_timeout: Some(Duration::from_secs(20)),
                strategy: ConnectStrategy::Fallback,
                ..Default::default()
            })),
        ).await;

        match result {
            Ok(Ok(_)) => {
                match tokio::time::timeout(Duration::from_secs(15), client.get_server_info()).await {
                    Ok(Ok(info)) if info.network_id == expected_network && info.is_synced => return Ok(()),
                    Ok(Ok(info)) if info.network_id != expected_network => {
                        last_error = format!("resolved node {endpoint} is on {:?}, expected {:?}", info.network_id, expected_network);
                    }
                    Ok(Ok(_)) => last_error = format!("resolved node {endpoint} is not synchronized"),
                    Ok(Err(error)) => last_error = format!("wRPC receive channel failed at {endpoint}: {error}"),
                    Err(_) => last_error = format!("server-info request timed out at {endpoint}"),
                }
            }
            Ok(Err(error)) => last_error = format!("wRPC connection failed at {endpoint}: {error}"),
            Err(_) => last_error = format!("wRPC connection timed out at {endpoint}"),
        }

        let _ = client.disconnect().await;
        if attempt < ATTEMPTS {
            tokio::time::sleep(Duration::from_millis(500 * u64::from(attempt))).await;
        }
    }

    Err(format!("{operation}: unable to connect to a synchronized public Kaspa wRPC node after {ATTEMPTS} fresh resolver selections: {last_error}"))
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
        // All discovery and maturity inputs come from the selected network's REST API.
        let (daa_score, all_entries) = fetch_rest_wallet_snapshot(network_id, &sender).await?;
        // Rusty-Kaspa v2.3.0 currently has testnet maturity parameters for TN10 but
        // not TN11. Both are Kaspa test networks and use the same wallet maturity
        // windows; use the official testnet parameter set for TN11 as well.
        let params_network = if network_id.to_string().eq_ignore_ascii_case("testnet-11") {
            NetworkId::from_str("testnet-10").expect("valid testnet-10 network id")
        } else {
            network_id
        };
        let params = NetworkParams::from(params_network);
        let mut mature_entries = Vec::new();
        let mut pending_count = 0usize;
        let mut stasis_count = 0usize;
        for entry in all_entries {
            match entry.maturity(params, daa_score) {
                Maturity::Confirmed => mature_entries.push(UtxoEntryReference::from(entry)),
                Maturity::Pending => pending_count += 1,
                Maturity::Stasis => stasis_count += 1,
            }
        }
        if mature_entries.is_empty() {
            return Err(format!(
                "No mature spendable UTXOs are available. REST reports {pending_count} pending and {stasis_count} coinbase-stasis UTXO(s); no transaction was signed or broadcast."
            ));
        }

        let destination = PaymentOutput::new(recipient, amount_sompi).into();
        let settings = GeneratorSettings::try_new_with_iterator(
            network_id,
            Box::new(mature_entries.into_iter()),
            None,
            sender.clone(),
            1,
            1,
            destination,
            Some(fee_rate_sompi_per_gram),
            Fees::SenderPays(0),
            None,
            None,
        ).map_err(|error| format!("Official transaction generator setup failed: {error}"))?;

        let generator = Generator::try_new(settings, Some(Arc::new(signer)), None)
            .map_err(|error| format!("Official transaction generator initialization failed: {error}"))?;

        let mut final_txid: Option<String> = None;
        let mut total_fees = 0u64;
        let mut total_mass = 0u64;
        let mut generated = 0usize;
        while let Some(pending) = generator.generate_transaction()
            .map_err(|error| format!("Official transaction generation failed: {error}"))? {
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
            // REST is the only submission transport. No wRPC client is opened or used.
            let accepted_txid = submit_signed_transaction_rest(
                network_id,
                pending.rpc_transaction(),
                &txid,
            ).await?;
            if is_final {
                final_txid = Some(accepted_txid);
            }
        }

        let txid = final_txid.ok_or_else(|| {
            "Official Generator produced no final transaction; check mature balance and fee rate".to_string()
        })?;
        Ok((txid, total_fees, total_mass))
    })
}


/// Consolidate every mature wallet UTXO into one sender-owned output using the
/// official Rusty-Kaspa Generator. No transaction is submitted unless the
/// generator produces exactly one transaction, so compounding is atomic from
/// the user's point of view and cannot silently submit partial batches.
pub fn compound_and_submit(
    signer: NativeKaspaSigner,
    network_id_text: &str,
    fee_rate_sompi_per_gram: f64,
) -> Result<(String, u64, u64, u64, u64), String> {
    if !fee_rate_sompi_per_gram.is_finite() || fee_rate_sompi_per_gram <= 0.0 {
        return Err("Fee rate must be a finite positive number".into());
    }
    let network_id = NetworkId::from_str(network_id_text)
        .map_err(|error| format!("Invalid Kaspa network id: {error}"))?;
    let sender = signer.address().clone();

    runtime()?.block_on(async move {
        let client = Arc::new(
            KaspaRpcClient::new(
                WrpcEncoding::Borsh, None, Some(Resolver::default()),
                Some(network_id), None,
            ).map_err(|error| format!("Unable to create native wRPC client: {error}"))?,
        );
        connect_public_kaspa(&client, network_id, "UTXO compounding").await?;

        let server_info = match client.get_server_info().await {
            Ok(info) => info,
            Err(error) => {
                let _ = client.disconnect().await;
                return Err(format!("Unable to verify Kaspa node: {error}"));
            }
        };
        if !server_info.is_synced || server_info.network_id != network_id {
            let _ = client.disconnect().await;
            return Err("Kaspa node is unsynced or on the wrong network; refusing to compound".into());
        }

        let rpc = Rpc::new(client.rpc_api(), client.rpc_ctl().clone());
        let processor = UtxoProcessor::new(Some(rpc), Some(network_id), None, None);
        let context = UtxoContext::new(&processor, UtxoContextBinding::default());
        let operation = async {
            processor.start().await
                .map_err(|error| format!("Unable to start official UtxoProcessor: {error}"))?;
            let daa_score = tokio::time::timeout(Duration::from_secs(30), async {
                loop {
                    if let Some(score) = processor.current_daa_score() {
                        if processor.is_synced() { break score; }
                    }
                    tokio::time::sleep(Duration::from_millis(100)).await;
                }
            }).await.map_err(|_| "Timed out waiting for synchronized UTXO state".to_string())?;

            context.scan_and_register_addresses(vec![sender.clone()], Some(daa_score)).await
                .map_err(|error| format!("Official UTXO scan failed: {error}"))?;
            let mature_count = context.mature_utxo_size() as u64;
            if mature_count < 2 {
                return Err(format!("Compounding requires at least 2 mature UTXOs; found {mature_count}"));
            }

            let settings = GeneratorSettings::try_new_with_context(
                context.clone(),
                None,
                sender.clone(),
                1,
                1,
                PaymentDestination::Change,
                Some(fee_rate_sompi_per_gram),
                // The official Rusty-Kaspa sweep/compound path requires no
                // priority-fee mode. SenderPays/ReceiverPays are invalid here.
                Fees::None,
                None,
                None,
            ).map_err(|error| format!("Official compound generator setup failed: {error}"))?;
            let generator = Generator::try_new(settings, Some(Arc::new(signer)), None)
                .map_err(|error| format!("Official compound generator initialization failed: {error}"))?;

            let mut pending_transactions = Vec::new();
            while let Some(pending) = generator.generate_transaction()
                .map_err(|error| format!("Official compound generation failed: {error}"))? {
                pending_transactions.push(pending);
                if pending_transactions.len() > 1 {
                    return Err("Compounding would require multiple transactions; refusing partial consolidation".into());
                }
            }
            if pending_transactions.len() != 1 {
                return Err("No single compound transaction could be generated from mature UTXOs".into());
            }

            let pending = pending_transactions.pop().expect("one pending transaction checked");
            let txid = pending.id().to_string();
            let fees = pending.fees();
            let mass = pending.mass();
            let output_sompi = pending.aggregate_output_value();
            pending.try_sign()
                .map_err(|error| format!("Native compound signing failed: {error}"))?;
            let accepted_txid = submit_signed_transaction_rest(
                network_id,
                pending.rpc_transaction(),
                &txid,
            ).await
            .map_err(|error| format!("Native compound REST submission failed: {error}"))?;
            Ok((accepted_txid, fees, mass, mature_count, output_sompi))
        }.await;

        let _ = processor.stop().await;
        let _ = context.clear().await;
        let _ = client.disconnect().await;
        operation
    })
}



/// Opaque native review session. The signed transaction, UTXO references,
/// RPC client and processor remain in Rust until explicit submit/cancel.
struct PreparedFullBalanceNative {
    pending: PendingTransaction,
    network_id: NetworkId,
    client: Arc<KaspaRpcClient>,
    processor: UtxoProcessor,
    context: UtxoContext,
}

static PREPARED_FULL_BALANCE: OnceLock<Mutex<HashMap<u64, PreparedFullBalanceNative>>> = OnceLock::new();
static NEXT_PREPARED_ID: AtomicU64 = AtomicU64::new(1);

fn prepared_full_balance_sessions() -> &'static Mutex<HashMap<u64, PreparedFullBalanceNative>> {
    PREPARED_FULL_BALANCE.get_or_init(|| Mutex::new(HashMap::new()))
}

/// Prepare and sign a full-balance sweep without broadcasting. Only metadata and
/// an opaque handle leave Rust; Kotlin cannot inspect or mutate the signed tx.
pub fn prepare_full_balance(
    signer: NativeKaspaSigner,
    network_id_text: &str,
    recipient_text: &str,
    fee_rate_sompi_per_gram: f64,
) -> Result<(u64, String, u64, u64, u64, u64), String> {
    if !fee_rate_sompi_per_gram.is_finite() || fee_rate_sompi_per_gram <= 0.0 {
        return Err("Fee rate must be a finite positive number".into());
    }
    let network_id = NetworkId::from_str(network_id_text)
        .map_err(|error| format!("Invalid Kaspa network id: {error}"))?;
    let sender = signer.address().clone();
    let recipient = Address::try_from(recipient_text)
        .map_err(|error| format!("Invalid recipient address: {error}"))?;
    if sender == recipient {
        return Err("Full-balance destination must differ from the source wallet".into());
    }

    runtime()?.block_on(async move {
        let client = Arc::new(KaspaRpcClient::new(
            WrpcEncoding::Borsh, None, Some(Resolver::default()), Some(network_id), None,
        ).map_err(|error| format!("Unable to create native wRPC client: {error}"))?);
        connect_public_kaspa(&client, network_id, "full-balance transfer").await?;
        let server_info = match client.get_server_info().await {
            Ok(info) => info,
            Err(error) => {
                let _ = client.disconnect().await;
                return Err(format!("Unable to verify Kaspa node: {error}"));
            }
        };
        if !server_info.is_synced || server_info.network_id != network_id {
            let _ = client.disconnect().await;
            return Err("Kaspa node is unsynced or on the wrong network; refusing full-balance preparation".into());
        }

        let rpc = Rpc::new(client.rpc_api(), client.rpc_ctl().clone());
        let processor = UtxoProcessor::new(Some(rpc), Some(network_id), None, None);
        let context = UtxoContext::new(&processor, UtxoContextBinding::default());
        let operation = async {
            processor.start().await
                .map_err(|error| format!("Unable to start official UtxoProcessor: {error}"))?;
            let daa_score = tokio::time::timeout(Duration::from_secs(30), async {
                loop {
                    if let Some(score) = processor.current_daa_score() {
                        if processor.is_synced() { break score; }
                    }
                    tokio::time::sleep(Duration::from_millis(100)).await;
                }
            }).await.map_err(|_| "Timed out waiting for synchronized UTXO state".to_string())?;
            context.scan_and_register_addresses(vec![sender.clone()], Some(daa_score)).await
                .map_err(|error| format!("Official UTXO scan failed: {error}"))?;
            let mature_count = context.mature_utxo_size() as u64;
            if mature_count == 0 {
                return Err("No mature spendable UTXOs are available for full-balance transfer".into());
            }

            // PaymentDestination::Change with the recipient as change address is
            // Rusty-Kaspa's canonical sweep-all mode: every mature source UTXO is
            // consumed and the net amount is sent to the destination.
            let settings = GeneratorSettings::try_new_with_context(
                context.clone(), None, recipient.clone(), 1, 1,
                PaymentDestination::Change,
                Some(fee_rate_sompi_per_gram), Fees::None, None, None,
            ).map_err(|error| format!("Full-balance generator setup failed: {error}"))?;
            let generator = Generator::try_new(settings, Some(Arc::new(signer)), None)
                .map_err(|error| format!("Full-balance generator initialization failed: {error}"))?;

            let mut pending_items = Vec::new();
            while let Some(pending) = generator.generate_transaction()
                .map_err(|error| format!("Full-balance generation failed: {error}"))? {
                pending_items.push(pending);
                if pending_items.len() > 1 {
                    return Err("Full-balance sweep exceeds the single-transaction mass limit; no transaction was broadcast".into());
                }
            }
            if pending_items.len() != 1 {
                return Err("Rusty-Kaspa could not prepare a single full-balance transaction".into());
            }
            let pending = pending_items.pop().expect("exactly one pending transaction checked");
            if !pending.is_final() {
                return Err("Rusty-Kaspa produced a non-final transaction for a full-balance sweep".into());
            }
            let txid = pending.id().to_string();
            let amount = pending.aggregate_output_value();
            let fees = pending.fees();
            let mass = pending.mass();
            let inputs = pending.utxo_entries().len() as u64;
            let input_total = pending.aggregate_input_value();
            if amount == 0 || input_total.checked_sub(amount) != Some(fees) {
                return Err("Native full-balance amount/fee conservation check failed".into());
            }
            pending.try_sign()
                .map_err(|error| format!("Native full-balance signing failed: {error}"))?;
            let id = NEXT_PREPARED_ID.fetch_add(1, Ordering::Relaxed);
            if id == 0 {
                return Err("Native full-balance session id exhausted".into());
            }
            let session = PreparedFullBalanceNative {
                pending, network_id, client: client.clone(), processor: processor.clone(), context: context.clone(),
            };
            prepared_full_balance_sessions().lock()
                .map_err(|_| "Native prepared transaction registry is unavailable".to_string())?
                .insert(id, session);
            Ok((id, txid, amount, fees, mass, inputs))
        }.await;

        if operation.is_err() {
            let _ = processor.stop().await;
            let _ = context.clear().await;
            let _ = client.disconnect().await;
        }
        operation
    })
}

/// Submit exactly the reviewed native transaction. The registry entry is removed
/// before submission, making handles one-shot even when the RPC result is uncertain.
pub fn submit_prepared_full_balance(id: u64) -> Result<String, String> {
    let session = prepared_full_balance_sessions().lock()
        .map_err(|_| "Native prepared transaction registry is unavailable".to_string())?
        .remove(&id)
        .ok_or_else(|| "Prepared full-balance session is missing, expired, or already consumed".to_string())?;
    runtime()?.block_on(async move {
        let txid = session.pending.id().to_string();
        let result = submit_signed_transaction_rest(
            session.network_id,
            session.pending.rpc_transaction(),
            &txid,
        ).await
        .map_err(|error| format!("Native full-balance REST submission failed: {error}"));
        let _ = session.processor.stop().await;
        let _ = session.context.clear().await;
        let _ = session.client.disconnect().await;
        result
    })
}

/// Cancel a review without broadcasting; the native transaction and RPC state
/// are discarded and the handle cannot be reused.
pub fn cancel_prepared_full_balance(id: u64) -> Result<(), String> {
    let session = prepared_full_balance_sessions().lock()
        .map_err(|_| "Native prepared transaction registry is unavailable".to_string())?
        .remove(&id)
        .ok_or_else(|| "Prepared full-balance session is missing or already consumed".to_string())?;
    runtime()?.block_on(async move {
        let _ = session.processor.stop().await;
        let _ = session.context.clear().await;
        let _ = session.client.disconnect().await;
        Ok(())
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


/// Verify a candidate KCC-20 reference program against the selected node's
/// current UTXO set. The caller may obtain program bytes from an indexer or
/// transaction scanner, but neither its claimed script nor covenant ID is
/// trusted: the outpoint is looked up again through wRPC and the returned
/// node UtxoEntry is what the native P2SH/covenant verifier authenticates.
/// Fetch a candidate reference outpoint from the selected synchronized node,
/// bind its returned UTXO entry to the supplied redeem program, and return the
/// authenticated cell with its exact outpoint. The caller never supplies UTXO
/// metadata, scriptPubKey, or covenant ID.
pub fn fetch_authenticated_kcc20_reference_cell_from_node(
    network_id_text: &str,
    token_cell_address_text: &str,
    transaction_id_text: &str,
    output_index: u32,
    program: Vec<u8>,
    family_id: kaspa_hashes::Hash,
) -> Result<crate::kcc20::AuthenticatedKcc20Cell, String> {
    let network_id = NetworkId::from_str(network_id_text)
        .map_err(|error| format!("Invalid Kaspa network id: {error}"))?;
    let token_address = Address::try_from(token_cell_address_text)
        .map_err(|error| format!("Invalid KCC-20 reference-cell address: {error}"))?;
    if program.is_empty() || transaction_id_text.trim().is_empty() {
        return Err("KCC-20 reference program and outpoint are required".into());
    }

    runtime()?.block_on(async move {
        let client = Arc::new(KaspaRpcClient::new(
            WrpcEncoding::Borsh, None, Some(Resolver::default()), Some(network_id), None,
        ).map_err(|error| format!("Unable to create reference-cell wRPC client: {error}"))?);
        connect_public_kaspa(&client, network_id, "KCC-20 reference-cell authentication").await?;

        let result = async {
            let info = client.get_server_info().await
                .map_err(|error| format!("Unable to verify reference-cell node: {error}"))?;
            if !info.is_synced || info.network_id != network_id {
                return Err("Reference-cell node is unsynchronized or on the wrong network".into());
            }
            let entries = client.rpc_api().get_utxos_by_addresses(vec![token_address.clone()]).await
                .map_err(|error| format!("Node reference-cell UTXO lookup failed: {error}"))?;
            let candidate = entries.into_iter().find(|utxo| {
                utxo.outpoint.transaction_id.to_string().eq_ignore_ascii_case(transaction_id_text.trim())
                    && utxo.outpoint.index == output_index
                    && utxo.address.as_ref() == Some(&token_address)
            }).ok_or_else(|| "Reference-cell outpoint is not currently unspent at the supplied address".to_string())?;

            let node_entry = UtxoEntry::new(
                candidate.utxo_entry.amount,
                candidate.utxo_entry.script_public_key.clone(),
                candidate.utxo_entry.block_daa_score,
                candidate.utxo_entry.is_coinbase,
                candidate.utxo_entry.covenant_id.map(Into::into),
            );
            let state = crate::kcc20::authenticate_reference_cell(&program, &node_entry, &family_id)
                .map_err(|error| format!("Node-authenticated KCC-20 reference-cell check failed: {error:?}"))?;
            Ok(crate::kcc20::AuthenticatedKcc20Cell {
                outpoint: candidate.outpoint.clone().into(),
                state,
                program,
            })
        }.await;
        let _ = client.disconnect().await;
        result
    })
}

/// Compatibility helper for callers that only need the decoded KIP-20 state.
pub fn verify_kcc20_reference_cell_from_node(
    network_id_text: &str,
    token_cell_address_text: &str,
    transaction_id_text: &str,
    output_index: u32,
    program: Vec<u8>,
    family_id: kaspa_hashes::Hash,
) -> Result<crate::kcc20::Kcc20State, String> {
    fetch_authenticated_kcc20_reference_cell_from_node(
        network_id_text, token_cell_address_text, transaction_id_text,
        output_index, program, family_id,
    ).map(|cell| cell.state)
}

/// A spendable KCC-20 UTXO selected from the connected node. Token cells are
/// identified by their authenticated KIP-20 family id; funding inputs must be
/// ordinary address UTXOs without a covenant id.
#[derive(Clone, Debug)]
pub struct NativeKcc20SpendInput {
    pub is_token_cell: bool,
    pub input: crate::kcc20::Kcc20BuildInput,
}

/// Discovery result owns the live RPC connection and the exact node-selected
/// inputs. The client remains connected for preparation/review/submission;
/// callers must disconnect it only when preparation fails or the session ends.
pub struct NativeKcc20Discovery {
    pub inputs: Vec<NativeKcc20SpendInput>,
    pub client: Arc<KaspaRpcClient>,
    pub network_id: NetworkId,
    pub token_cell_addresses: Vec<Address>,
}

impl NativeKcc20Discovery {
    /// Fetch and authenticate one reference-cell candidate through the exact
    /// RPC connection retained by discovery. The caller supplies only an
    /// outpoint and candidate program; all UTXO metadata comes from this node.
    pub fn authenticate_reference_cell(
        &self,
        token_cell_address_text: &str,
        transaction_id_text: &str,
        output_index: u32,
        program: Vec<u8>,
        family_id: kaspa_hashes::Hash,
    ) -> Result<crate::kcc20::AuthenticatedKcc20Cell, String> {
        if program.is_empty() || transaction_id_text.trim().is_empty() {
            return Err("KCC-20 reference program and outpoint are required".into());
        }
        let token_address = Address::try_from(token_cell_address_text)
            .map_err(|error| format!("Invalid KCC-20 reference-cell address: {error}"))?;
        let transaction_id = transaction_id_text.trim().to_owned();
        runtime()?.block_on(async {
            let info = self.client.get_server_info().await
                .map_err(|error| format!("Unable to verify retained KCC-20 node: {error}"))?;
            if !info.is_synced || info.network_id != self.network_id {
                return Err("Retained KCC-20 node is unsynchronized or on the wrong network".into());
            }
            let entries = self.client.rpc_api()
                .get_utxos_by_addresses(vec![token_address.clone()]).await
                .map_err(|error| format!("Retained-node reference-cell lookup failed: {error}"))?;
            let candidate = entries.into_iter().find(|utxo| {
                utxo.outpoint.transaction_id.to_string().eq_ignore_ascii_case(&transaction_id)
                    && utxo.outpoint.index == output_index
                    && utxo.address.as_ref() == Some(&token_address)
            }).ok_or_else(|| "Reference-cell outpoint is not currently unspent at the supplied address on the discovery node".to_string())?;

            let node_entry = UtxoEntry::new(
                candidate.utxo_entry.amount,
                candidate.utxo_entry.script_public_key.clone(),
                candidate.utxo_entry.block_daa_score,
                candidate.utxo_entry.is_coinbase,
                candidate.utxo_entry.covenant_id.map(Into::into),
            );
            let state = crate::kcc20::authenticate_reference_cell(&program, &node_entry, &family_id)
                .map_err(|error| format!("Retained-node KCC-20 reference-cell authentication failed: {error:?}"))?;
            Ok(crate::kcc20::AuthenticatedKcc20Cell {
                outpoint: candidate.outpoint.into(),
                state,
                program,
            })
        })
    }

    /// Close a discovery-only RPC session. Prepared transactions instead move
    /// the client into the prepared-session registry and must not call this.
    pub fn disconnect(self) -> Result<(), String> {
        runtime()?.block_on(async move {
            self.client.disconnect().await
                .map_err(|error| format!("Unable to close KCC-20 discovery RPC client: {error}"))
        })
    }
}

/// Query the selected network's own UTXO index and intersect the response with
/// the synchronized wallet UtxoContext's mature set. This prevents Kotlin or an
/// external indexer from supplying fabricated outpoints or immature coinbase
/// outputs to the Rust KCC-20 transaction builder.
pub fn discover_kcc20_spend_inputs(
    signer: &NativeKaspaSigner,
    network_id_text: &str,
    token_cell_addresses_text: &str,
    family_id: kaspa_hashes::Hash,
    minimum_funding_sompi: u64,
) -> Result<NativeKcc20Discovery, String> {
    if minimum_funding_sompi == 0 {
        return Err("KCC-20 funding reserve must be greater than zero".into());
    }
    let network_id = NetworkId::from_str(network_id_text)
        .map_err(|error| format!("Invalid Kaspa network id: {error}"))?;
    let sender = signer.address().clone();
    let token_addresses: Vec<Address> = token_cell_addresses_text.split(',')
        .map(str::trim).filter(|value| !value.is_empty())
        .map(|value| Address::try_from(value).map_err(|error| format!("Invalid KCC-20 cell address: {error}")))
        .collect::<Result<_, _>>()?;
    if token_addresses.is_empty() || token_addresses.iter().any(|address| address == &sender) {
        return Err("KCC-20 requires one or more distinct covenant-cell addresses".into());
    }

    runtime()?.block_on(async move {
        let client = Arc::new(
            KaspaRpcClient::new(
                WrpcEncoding::Borsh, None, Some(Resolver::default()),
                Some(network_id), None,
            ).map_err(|error| format!("Unable to create native KCC-20 wRPC client: {error}"))?,
        );
        connect_public_kaspa(&client, network_id, "KCC20").await?;

        let operation = async {
            let server_info = client.get_server_info().await
                .map_err(|error| format!("Unable to verify KCC-20 node: {error}"))?;
            if !server_info.is_synced || server_info.network_id != network_id {
                return Err("KCC-20 node is unsynchronized or on the wrong network".into());
            }

            let rpc = Rpc::new(client.rpc_api(), client.rpc_ctl().clone());
            let processor = UtxoProcessor::new(Some(rpc), Some(network_id), None, None);
            let context = UtxoContext::new(&processor, UtxoContextBinding::default());
            processor.start().await
                .map_err(|error| format!("Unable to start KCC-20 UTXO processor: {error}"))?;
            let scan = async {
                let daa_score = tokio::time::timeout(Duration::from_secs(30), async {
                    loop {
                        if let Some(score) = processor.current_daa_score() {
                            if processor.is_synced() { break score; }
                        }
                        tokio::time::sleep(Duration::from_millis(100)).await;
                    }
                }).await.map_err(|_| "Timed out waiting for synchronized KCC-20 UTXO state".to_string())?;

                let mut addresses = vec![sender.clone()];
                addresses.extend(token_addresses.iter().cloned());
                context.scan_and_register_addresses(addresses.clone(), Some(daa_score)).await
                    .map_err(|error| format!("KCC-20 UTXO scan failed: {error}"))?;

                // The RPC response carries outpoints; the wallet context supplies
                // the authoritative maturity-filtered set.
                let mature = context.get_utxos(Some(addresses.clone()), None).await
                    .map_err(|error| format!("Unable to read mature KCC-20 UTXOs: {error}"))?;
                let node_utxos = client.rpc_api().get_utxos_by_addresses(addresses).await
                    .map_err(|error| format!("Node KCC-20 UTXO query failed: {error}"))?;

                let mut token_inputs = Vec::new();
                let mut funding_inputs = Vec::new();
                for utxo in node_utxos {
                    let is_mature = mature.iter().any(|entry| {
                        entry.outpoint.transaction_id() == utxo.outpoint.transaction_id
                            && entry.outpoint.index() == utxo.outpoint.index
                            && entry.amount == utxo.utxo_entry.amount
                            && entry.script_public_key == utxo.utxo_entry.script_public_key
                            && entry.block_daa_score == utxo.utxo_entry.block_daa_score
                            && entry.is_coinbase == utxo.utxo_entry.is_coinbase
                            && entry.covenant_id == utxo.utxo_entry.covenant_id.map(Into::into)
                    });
                    if !is_mature { continue; }
                    let address = match utxo.address.as_ref() {
                        Some(address) => address,
                        None => continue,
                    };
                    let is_token_cell = token_addresses.contains(address);
                    if is_token_cell && utxo.utxo_entry.covenant_id.map(Into::into) != Some(family_id) { continue; }
                    if !is_token_cell && (address != &sender || utxo.utxo_entry.covenant_id.is_some()) { continue; }

                    let entry = UtxoEntry::new(
                        utxo.utxo_entry.amount,
                        utxo.utxo_entry.script_public_key.clone(),
                        utxo.utxo_entry.block_daa_score,
                        utxo.utxo_entry.is_coinbase,
                        utxo.utxo_entry.covenant_id.map(Into::into),
                    );
                    let candidate = NativeKcc20SpendInput {
                        is_token_cell,
                        input: crate::kcc20::Kcc20BuildInput {
                            outpoint: utxo.outpoint.clone().into(),
                            entry,
                            sequence: u64::MAX,
                            compute_budget: 0,
                            signature_script: Vec::new(),
                        },
                    };
                    if is_token_cell { token_inputs.push(candidate); }
                    else { funding_inputs.push(candidate); }
                }

                token_inputs.sort_by_key(|candidate| (candidate.input.outpoint.transaction_id, candidate.input.outpoint.index));
                if token_inputs.is_empty() {
                    return Err("No mature node-indexed KCC-20 cells for this covenant family were found".into());
                }
                // Keep every mature node-discovered token outpoint available here.
                // The existing Kotlin selector chooses the minimal value-covering cells;
                // truncating by txid before matching those selected outpoints can discard
                // the actual largest/needed cells.

                funding_inputs.sort_by(|a, b| b.input.entry.amount.cmp(&a.input.entry.amount));
                let mut funding_total = 0u64;
                let mut selected_funding = Vec::new();
                for candidate in funding_inputs {
                    if funding_total >= minimum_funding_sompi { break; }
                    funding_total = funding_total.checked_add(candidate.input.entry.amount)
                        .ok_or_else(|| "KCC-20 funding amount overflow".to_string())?;
                    selected_funding.push(candidate);
                    if selected_funding.len() >= 8 { break; }
                }
                if funding_total < minimum_funding_sompi {
                    return Err(format!(
                        "Insufficient mature KAS funding UTXOs: need {minimum_funding_sompi} sompi, found {funding_total}"
                    ));
                }
                token_inputs.extend(selected_funding);
                Ok(token_inputs)
            }.await;
            let _ = processor.stop().await;
            let _ = context.clear().await;
            scan
        }.await;
        match operation {
            Ok(inputs) => Ok(NativeKcc20Discovery {
                inputs,
                client,
                network_id,
                token_cell_addresses: token_addresses,
            }),
            Err(error) => {
                let _ = client.disconnect().await;
                Err(error)
            }
        }
    })
}

/// Revalidate every selected KCC-20 input against a fresh synchronized
/// UtxoProcessor snapshot and the node's current address UTXO response.
/// This must be called immediately before a prepared transaction is submitted.
pub fn revalidate_kcc20_spend_inputs(
    signer: &NativeKaspaSigner,
    network_id_text: &str,
    token_cell_address_text: &str,
    family_id: kaspa_hashes::Hash,
    selected: &[NativeKcc20SpendInput],
) -> Result<(), String> {
    if selected.is_empty() {
        return Err("Cannot revalidate an empty KCC-20 input set".into());
    }
    let network_id = NetworkId::from_str(network_id_text)
        .map_err(|error| format!("Invalid Kaspa network id: {error}"))?;
    let sender = signer.address().clone();
    let token_address = Address::try_from(token_cell_address_text)
        .map_err(|error| format!("Invalid KCC-20 cell address: {error}"))?;
    runtime()?.block_on(async move {
        let client = Arc::new(KaspaRpcClient::new(
            WrpcEncoding::Borsh, None, Some(Resolver::default()), Some(network_id), None,
        ).map_err(|error| format!("Unable to create KCC-20 revalidation client: {error}"))?);
        connect_public_kaspa(&client, network_id, "KCC-20 pre-submit UTXO revalidation").await?;
        let rpc = Rpc::new(client.rpc_api(), client.rpc_ctl().clone());
        let processor = UtxoProcessor::new(Some(rpc), Some(network_id), None, None);
        let context = UtxoContext::new(&processor, UtxoContextBinding::default());
        let result = async {
            processor.start().await
                .map_err(|error| format!("Unable to start pre-submit UTXO processor: {error}"))?;
            let daa_score = tokio::time::timeout(Duration::from_secs(30), async {
                loop {
                    if let Some(score) = processor.current_daa_score() {
                        if processor.is_synced() { break score; }
                    }
                    tokio::time::sleep(Duration::from_millis(100)).await;
                }
            }).await.map_err(|_| "Timed out waiting for synchronized pre-submit UTXO state".to_string())?;
            let addresses = vec![sender.clone(), token_address.clone()];
            context.scan_and_register_addresses(addresses.clone(), Some(daa_score)).await
                .map_err(|error| format!("Pre-submit KCC-20 address scan failed: {error}"))?;
            let mature = context.get_utxos(Some(addresses.clone()), None).await
                .map_err(|error| format!("Unable to read mature pre-submit UTXOs: {error}"))?;
            let live = client.rpc_api().get_utxos_by_addresses(addresses).await
                .map_err(|error| format!("Live pre-submit node UTXO query failed: {error}"))?;

            for selected_input in selected {
                let outpoint = &selected_input.input.outpoint;
                let live_entry = live.iter().find(|utxo| {
                    utxo.outpoint.transaction_id == outpoint.transaction_id
                        && utxo.outpoint.index == outpoint.index
                }).ok_or_else(|| format!(
                    "KCC-20 input {}:{} is no longer unspent; refusing broadcast",
                    outpoint.transaction_id, outpoint.index
                ))?;
                let is_mature = mature.iter().any(|entry| {
                    entry.outpoint.transaction_id() == live_entry.outpoint.transaction_id
                        && entry.outpoint.index() == live_entry.outpoint.index
                        && entry.amount == live_entry.utxo_entry.amount
                        && entry.script_public_key == live_entry.utxo_entry.script_public_key
                        && entry.block_daa_score == live_entry.utxo_entry.block_daa_score
                        && entry.is_coinbase == live_entry.utxo_entry.is_coinbase
                        && entry.covenant_id == live_entry.utxo_entry.covenant_id.map(Into::into)
                });
                if !is_mature {
                    return Err(format!(
                        "KCC-20 input {}:{} is no longer mature in the wallet UTXO context",
                        outpoint.transaction_id, outpoint.index
                    ));
                }
                let entry = &live_entry.utxo_entry;
                if entry.amount != selected_input.input.entry.amount
                    || entry.script_public_key != selected_input.input.entry.script_public_key
                    || entry.block_daa_score != selected_input.input.entry.block_daa_score
                    || entry.is_coinbase != selected_input.input.entry.is_coinbase
                    || entry.covenant_id.map(Into::into) != selected_input.input.entry.covenant_id
                {
                    return Err("A selected KCC-20 input changed since transaction preparation; refusing broadcast".into());
                }
                let address = live_entry.address.as_ref()
                    .ok_or_else(|| "Node omitted the address for a selected KCC-20 input".to_string())?;
                if selected_input.is_token_cell {
                    if address != &token_address
                        || entry.covenant_id.map(Into::into) != Some(family_id)
                    {
                        return Err("Selected token input no longer matches its KIP-20 covenant family".into());
                    }
                } else if address != &sender || entry.covenant_id.is_some() {
                    return Err("Selected funding input is no longer a plain wallet UTXO".into());
                }
            }
            Ok(())
        }.await;
        let _ = processor.stop().await;
        let _ = context.clear().await;
        let _ = client.disconnect().await;
        result
    })
}

/// Native KCC-20 review session. The signed transaction and its exact UTXO
/// context never leave Rust; the connected wRPC client is retained until the
/// session is submitted or explicitly cancelled.
pub struct PreparedKcc20Native {
    transaction: kaspa_consensus_core::tx::Transaction,
    entries: Vec<UtxoEntry>,
    selected_inputs: Vec<NativeKcc20SpendInput>,
    client: Arc<KaspaRpcClient>,
    network_id: NetworkId,
    family_id: kaspa_hashes::Hash,
    sender_address: Address,
    token_cell_addresses: Vec<Address>,
    fee_sompi: u64,
    mass: u64,
    created_at: std::time::Instant,
}

static PREPARED_KCC20: OnceLock<Mutex<HashMap<u64, PreparedKcc20Native>>> = OnceLock::new();
static NEXT_PREPARED_KCC20_ID: AtomicU64 = AtomicU64::new(1);

fn prepared_kcc20_sessions() -> &'static Mutex<HashMap<u64, PreparedKcc20Native>> {
    PREPARED_KCC20.get_or_init(|| Mutex::new(HashMap::new()))
}

/// Register a fully signed and consensus-validated transaction for explicit
/// user review. The caller must pass the same connected client used to select
/// its inputs; this function does not broadcast.
pub fn register_prepared_kcc20(
    transaction: kaspa_consensus_core::tx::Transaction,
    entries: Vec<UtxoEntry>,
    selected_inputs: Vec<NativeKcc20SpendInput>,
    client: Arc<KaspaRpcClient>,
    network_id: NetworkId,
    family_id: kaspa_hashes::Hash,
    sender_address: Address,
    token_cell_addresses: Vec<Address>,
    fee_sompi: u64,
    mass: u64,
) -> Result<(u64, String), String> {
    if transaction.inputs.len() != entries.len()
        || selected_inputs.is_empty()
        || selected_inputs.len() != entries.len()
        || fee_sompi == 0
        || mass == 0
    {
        return Err("Refusing to register an incomplete KCC-20 prepared transaction".into());
    }
    for ((tx_input, entry), selected) in transaction.inputs.iter()
        .zip(entries.iter())
        .zip(selected_inputs.iter())
    {
        let selected_outpoint = &selected.input.outpoint;
        if tx_input.previous_outpoint.transaction_id != selected_outpoint.transaction_id
            || tx_input.previous_outpoint.index != selected_outpoint.index
            || entry.amount != selected.input.entry.amount
            || entry.script_public_key != selected.input.entry.script_public_key
            || entry.block_daa_score != selected.input.entry.block_daa_score
            || entry.is_coinbase != selected.input.entry.is_coinbase
            || entry.covenant_id != selected.input.entry.covenant_id
            || (selected.is_token_cell != (entry.covenant_id == Some(family_id)))
        {
            return Err("Prepared KCC-20 transaction inputs do not exactly match the node-selected UTXO records".into());
        }
    }
    let id = NEXT_PREPARED_KCC20_ID.fetch_add(1, Ordering::Relaxed);
    if id == 0 {
        return Err("KCC-20 prepared-session identifier space exhausted".into());
    }
    let txid = transaction.id().to_string();
    let session = PreparedKcc20Native {
        transaction,
        entries,
        selected_inputs,
        client,
        network_id,
        family_id,
        sender_address,
        token_cell_addresses,
        fee_sompi,
        mass,
        created_at: std::time::Instant::now(),
    };
    let mut sessions = prepared_kcc20_sessions().lock()
        .map_err(|_| "KCC-20 prepared-session registry is unavailable".to_string())?;
    sessions.insert(id, session);
    Ok((id, txid))
}

/// Return read-only review metadata. Signed transaction bytes and signatures
/// are deliberately not exposed to Kotlin.
pub fn review_prepared_kcc20(id: u64) -> Result<String, String> {
    let sessions = prepared_kcc20_sessions().lock()
        .map_err(|_| "KCC-20 prepared-session registry is unavailable".to_string())?;
    let session = sessions.get(&id)
        .ok_or_else(|| "KCC-20 prepared transaction was not found or has expired".to_string())?;
    if session.created_at.elapsed() > Duration::from_secs(300) {
        return Err("KCC-20 prepared transaction expired; prepare it again".into());
    }
    let token_count = session.selected_inputs.iter().filter(|input| input.is_token_cell).count();
    let funding_count = session.selected_inputs.len() - token_count;
    let input_sompi = session.entries.iter().try_fold(0u64, |sum, entry| {
        sum.checked_add(entry.amount).ok_or_else(|| "KCC-20 review amount overflow".to_string())
    })?;
    let output_sompi = session.transaction.outputs.iter().try_fold(0u64, |sum, output| {
        sum.checked_add(output.value).ok_or_else(|| "KCC-20 review amount overflow".to_string())
    })?;
    let txid = session.transaction.id();
    Ok(format!(
        "{}|{}|{}|{}|{}|{}|{}|{}|{}|{}",
        txid,
        session.network_id,
        session.family_id,
        session.fee_sompi,
        session.mass,
        token_count,
        funding_count,
        input_sompi,
        output_sompi,
        session.created_at.elapsed().as_secs()
    ))
}

/// Revalidate the retained session's exact node-selected UTXOs and submit the
/// already-signed transaction through the same RPC client used during prepare.
/// The session is one-shot: it is consumed whether submission succeeds or fails.
pub fn submit_prepared_kcc20(id: u64) -> Result<String, String> {
    let session = prepared_kcc20_sessions().lock()
        .map_err(|_| "KCC-20 prepared-session registry is unavailable".to_string())?
        .remove(&id)
        .ok_or_else(|| "KCC-20 prepared transaction was not found, expired, or already consumed".to_string())?;

    runtime()?.block_on(async move {
        let result = async {
            if session.created_at.elapsed() > Duration::from_secs(300) {
                return Err("KCC-20 prepared transaction expired; prepare it again".to_string());
            }
            let info = session.client.get_server_info().await
                .map_err(|error| format!("Unable to verify retained KCC-20 RPC connection: {error}"))?;
            if !info.is_synced || info.network_id != session.network_id {
                return Err("Retained KCC-20 node is unsynchronized or on the wrong network".into());
            }

            let mut watched_addresses = vec![session.sender_address.clone()];
            watched_addresses.extend(session.token_cell_addresses.iter().cloned());
            let live = session.client.rpc_api().get_utxos_by_addresses(watched_addresses).await.map_err(|error| format!("KCC-20 pre-submit UTXO recheck failed: {error}"))?;

            for selected in &session.selected_inputs {
                let outpoint = &selected.input.outpoint;
                let current = live.iter().find(|entry| {
                    entry.outpoint.transaction_id == outpoint.transaction_id
                        && entry.outpoint.index == outpoint.index
                }).ok_or_else(|| format!(
                    "KCC-20 input {}:{} is no longer unspent; refusing broadcast",
                    outpoint.transaction_id, outpoint.index
                ))?;
                let entry = &current.utxo_entry;
                if entry.amount != selected.input.entry.amount
                    || entry.script_public_key != selected.input.entry.script_public_key
                    || entry.block_daa_score != selected.input.entry.block_daa_score
                    || entry.is_coinbase != selected.input.entry.is_coinbase
                    || entry.covenant_id.map(Into::into) != selected.input.entry.covenant_id
                {
                    return Err("A selected KCC-20 input changed since review; refusing broadcast".into());
                }
                let address = current.address.as_ref()
                    .ok_or_else(|| "Node omitted the address for a selected KCC-20 input".to_string())?;
                if selected.is_token_cell {
                    if !session.token_cell_addresses.contains(address)
                        || entry.covenant_id.map(Into::into) != Some(session.family_id)
                    {
                        return Err("Selected KCC-20 token input no longer matches its family".into());
                    }
                } else if address != &session.sender_address || entry.covenant_id.is_some() {
                    return Err("Selected KCC-20 funding input is no longer a plain wallet UTXO".into());
                }
            }

            let expected_txid = session.transaction.id().to_string();
            let rpc_transaction = RpcTransaction::from(&session.transaction);
            submit_signed_transaction_rest(session.network_id, rpc_transaction, &expected_txid)
                .await
                .map_err(|error| format!("KCC-20 REST broadcast failed: {error}"))
        }.await;
        let _ = session.client.disconnect().await;
        result
    })
}

/// Cancel and destroy a prepared KCC-20 session. Cancellation never broadcasts.
pub fn cancel_prepared_kcc20(id: u64) -> Result<(), String> {
    let session = prepared_kcc20_sessions().lock()
        .map_err(|_| "KCC-20 prepared-session registry is unavailable".to_string())?
        .remove(&id)
        .ok_or_else(|| "KCC-20 prepared transaction was not found or already consumed".to_string())?;
    runtime()?.block_on(async move {
        let _ = session.client.disconnect().await;
        Ok(())
    })
}

/// Construct a reference-template KCC-20 transfer from node-selected UTXOs.
/// Each token state is paired by exact outpoint with a cell that has already
/// passed authenticate_reference_cells(); caller ordering is never trusted.
/// The funding inputs are selected by discover_kcc20_spend_inputs() from the
/// synchronized wallet UTXO context and are appended after the token inputs.
pub fn build_node_selected_kcc20_reference_transfer(
    signer: &NativeKaspaSigner,
    network_id_text: &str,
    token_cell_addresses_text: &str,
    family_id: kaspa_hashes::Hash,
    minimum_funding_sompi: u64,
    authenticated_cells: &[crate::kcc20::AuthenticatedKcc20Cell],
    next_states: &[crate::kcc20::Kcc20State],
    token_output_kas_values: &[u64],
    change_script: kaspa_consensus_core::tx::ScriptPublicKey,
    fee_rate_sompi_per_gram: u64,
    params: &kaspa_consensus_core::config::params::Params,
) -> Result<(
    kaspa_consensus_core::tx::Transaction,
    Vec<UtxoEntry>,
    Vec<NativeKcc20SpendInput>,
    Arc<KaspaRpcClient>,
    NetworkId,
    u64,
    u64,
), String> {
    let discovery = discover_kcc20_spend_inputs(
        signer, network_id_text, token_cell_addresses_text, family_id, minimum_funding_sompi,
    )?;
    build_node_selected_kcc20_reference_transfer_from_discovery(
        discovery, authenticated_cells, next_states, token_output_kas_values,
        family_id, minimum_funding_sompi, change_script, fee_rate_sompi_per_gram, params,
    )
}

pub fn build_node_selected_kcc20_reference_transfer_from_discovery(
    discovery: NativeKcc20Discovery,
    authenticated_cells: &[crate::kcc20::AuthenticatedKcc20Cell],
    next_states: &[crate::kcc20::Kcc20State],
    token_output_kas_values: &[u64],
    family_id: kaspa_hashes::Hash,
    minimum_funding_sompi: u64,
    change_script: kaspa_consensus_core::tx::ScriptPublicKey,
    fee_rate_sompi_per_gram: u64,
    params: &kaspa_consensus_core::config::params::Params,
) -> Result<(
    kaspa_consensus_core::tx::Transaction,
    Vec<UtxoEntry>,
    Vec<NativeKcc20SpendInput>,
    Arc<KaspaRpcClient>,
    NetworkId,
    u64,
    u64,
), String> {
    if authenticated_cells.is_empty()
        || authenticated_cells.len() > crate::kcc20::DEFAULT_MAX_TOKEN_INPUTS
        || next_states.is_empty()
        || next_states.len() > crate::kcc20::DEFAULT_MAX_TOKEN_OUTPUTS
        || next_states.len() != token_output_kas_values.len()
    {
        return Err("KCC-20 input cells and continuation outputs have invalid independent counts".into());
    }

    // Token inputs and successor outputs are different ordered collections.
    // Sort only authenticated inputs to match node-selected input ordering;
    // preserve the caller's continuation order exactly as encoded by the
    // existing KCC-20 leader plan. Never zip output states to input cells.
    let mut authenticated = authenticated_cells.to_vec();
    authenticated.sort_by(|a, b| {
        (a.outpoint.transaction_id, a.outpoint.index)
            .cmp(&(b.outpoint.transaction_id, b.outpoint.index))
    });
    for (index, cell) in authenticated.iter().enumerate() {
        if cell.state.amount == 0
            || authenticated[..index].iter().any(|prior| prior.outpoint == cell.outpoint)
        {
            return Err("Authenticated KCC-20 cells contain a zero amount or duplicate outpoint".into());
        }
    }
    let ordered_next_states = next_states.to_vec();

    let discovered = &discovery.inputs;

    let discovered_tokens: Vec<_> = discovered.iter()
        .filter(|candidate| candidate.is_token_cell)
        .collect();

    let mut ordered_inputs = Vec::with_capacity(authenticated.len() + discovered.len());
    let mut selected_inputs = Vec::with_capacity(authenticated.len() + discovered.len());
    let mut ordered_states = Vec::with_capacity(authenticated.len());
    for cell in &authenticated {
        let candidate = discovered_tokens.iter()
            .find(|candidate| candidate.input.outpoint == cell.outpoint)
            .ok_or_else(|| "An authenticated KCC-20 state refers to an outpoint not selected as a live node UTXO".to_string())?;
        ordered_inputs.push(candidate.input.clone());
        selected_inputs.push((*candidate).clone());
        ordered_states.push(cell.state.clone());
    }

    let funding = discovered.iter().filter(|candidate| !candidate.is_token_cell);
    let mut funding_total = 0u64;
    for candidate in funding {
        funding_total = funding_total.checked_add(candidate.input.entry.amount)
            .ok_or_else(|| "KCC-20 funding amount overflow".to_string())?;
        ordered_inputs.push(candidate.input.clone());
        selected_inputs.push(candidate.clone());
    }
    if funding_total < minimum_funding_sompi {
        return Err("Node-selected ordinary-KAS inputs do not meet the funding reserve".into());
    }

    let (transaction, entries, fee, mass) = crate::kcc20::assemble_reference_transfer_with_fee(
        ordered_inputs,
        &ordered_states,
        &ordered_next_states,
        token_output_kas_values,
        family_id,
        change_script,
        fee_rate_sompi_per_gram,
        params,
    ).map_err(|error| format!("Node-selected KCC-20 transaction construction failed: {error:?}"))?;

    if entries.len() != transaction.inputs.len()
        || entries.iter().take(authenticated.len()).any(|entry| entry.covenant_id != Some(family_id))
        || entries.iter().skip(authenticated.len()).any(|entry| entry.covenant_id.is_some())
    {
        return Err("Constructed KCC-20 inputs failed token/funding covenant separation checks".into());
    }
    if selected_inputs.len() != entries.len()
        || selected_inputs.iter().zip(entries.iter()).any(|(selected, entry)| {
            selected.input.entry.amount != entry.amount
                || selected.input.entry.script_public_key != entry.script_public_key
                || selected.input.entry.block_daa_score != entry.block_daa_score
                || selected.input.entry.is_coinbase != entry.is_coinbase
                || selected.input.entry.covenant_id != entry.covenant_id
        })
    {
        let _ = runtime()?.block_on(discovery.client.disconnect());
        return Err("Selected KCC-20 input metadata does not match the transaction UTXO entries".into());
    }
    Ok((
        transaction,
        entries,
        selected_inputs,
        discovery.client,
        discovery.network_id,
        fee,
        mass,
    ))
}

/// Network-bound entrypoint for KCC-20 preparation. Consensus parameters
/// are selected in native Rust from the parsed wRPC NetworkId; callers cannot
/// supply or override consensus-sensitive parameters from Kotlin.
pub fn prepare_node_selected_kcc20_reference_transfer_for_network(
    signer: &NativeKaspaSigner,
    network_id_text: &str,
    token_cell_addresses_text: &str,
    family_id: kaspa_hashes::Hash,
    minimum_funding_sompi: u64,
    authenticated_cells: &[crate::kcc20::AuthenticatedKcc20Cell],
    next_states: &[crate::kcc20::Kcc20State],
    token_output_kas_values: &[u64],
    change_script: kaspa_consensus_core::tx::ScriptPublicKey,
    fee_rate_sompi_per_gram: u64,
) -> Result<(u64, String, u64, u64), String> {
    let network_id = NetworkId::from_str(network_id_text)
        .map_err(|error| format!("Invalid Kaspa network id: {error}"))?;
    let params = kaspa_consensus_core::config::params::Params::from(network_id);
    prepare_node_selected_kcc20_reference_transfer(
        signer,
        network_id_text,
        token_cell_addresses_text,
        family_id,
        minimum_funding_sompi,
        authenticated_cells,
        next_states,
        token_output_kas_values,
        change_script,
        fee_rate_sompi_per_gram,
        &params,
    )
}

/// Complete native prepare operation for the reference-template KCC-20 path.
/// It consumes the builder's exact node-selected inputs and retained RPC
/// connection, signs every token/funding input, converges fees, runs consensus
/// scripts, and only then registers the reviewed transaction. It never broadcasts.
/// Compatibility wrapper for callers that do not already own a discovery session.
pub fn prepare_node_selected_kcc20_reference_transfer(
    signer: &NativeKaspaSigner,
    network_id_text: &str,
    token_cell_addresses_text: &str,
    family_id: kaspa_hashes::Hash,
    minimum_funding_sompi: u64,
    authenticated_cells: &[crate::kcc20::AuthenticatedKcc20Cell],
    next_states: &[crate::kcc20::Kcc20State],
    token_output_kas_values: &[u64],
    change_script: kaspa_consensus_core::tx::ScriptPublicKey,
    fee_rate_sompi_per_gram: u64,
    params: &kaspa_consensus_core::config::params::Params,
) -> Result<(u64, String, u64, u64), String> {

    let discovery = discover_kcc20_spend_inputs(
        signer, network_id_text, token_cell_addresses_text, family_id, minimum_funding_sompi,
    )?;
    prepare_node_selected_kcc20_reference_transfer_from_discovery(
        signer, token_cell_addresses_text, family_id, minimum_funding_sompi, discovery,
        authenticated_cells, next_states, token_output_kas_values, change_script,
        fee_rate_sompi_per_gram, params,
    )
}

pub fn prepare_node_selected_kcc20_reference_transfer_from_discovery(
    signer: &NativeKaspaSigner,
    token_cell_addresses_text: &str,
    family_id: kaspa_hashes::Hash,
    minimum_funding_sompi: u64,
    discovery: NativeKcc20Discovery,
    authenticated_cells: &[crate::kcc20::AuthenticatedKcc20Cell],
    next_states: &[crate::kcc20::Kcc20State],
    token_output_kas_values: &[u64],
    change_script: kaspa_consensus_core::tx::ScriptPublicKey,
    fee_rate_sompi_per_gram: u64,
    params: &kaspa_consensus_core::config::params::Params,
) -> Result<(u64, String, u64, u64), String> {
    let (
        unsigned_tx,
        entries,
        selected_inputs,
        client,
        network_id,
        _builder_fee,
        _builder_mass,
    ) = build_node_selected_kcc20_reference_transfer_from_discovery(
        discovery,
        authenticated_cells,
        next_states,
        token_output_kas_values,
        family_id,
        minimum_funding_sompi,
        change_script,
        fee_rate_sompi_per_gram,
        params,
    )?;

    // Keep input-state/program ordering aligned with the builder's sorted
    // token inputs. Continuation states are transaction outputs, not per-input
    // successors; preserve their original leader-plan order independently.
    let mut ordered_cells = authenticated_cells.to_vec();
    ordered_cells.sort_by(|a, b| {
        (a.outpoint.transaction_id, a.outpoint.index)
            .cmp(&(b.outpoint.transaction_id, b.outpoint.index))
    });
    let token_states: Vec<_> = ordered_cells.iter().map(|cell| cell.state.clone()).collect();
    let programs: Vec<_> = ordered_cells.iter().map(|cell| cell.program.clone()).collect();
    let ordered_next_states = next_states.to_vec();

    let (signed_tx, final_fee, final_mass) =
        match crate::kcc20::sign_reprice_and_validate_reference_transfer(
            unsigned_tx,
            entries.clone(),
            signer,
            &token_states,
            &ordered_next_states,
            &programs,
            fee_rate_sompi_per_gram,
            params,
        ) {
            Ok(value) => value,
            Err(error) => {
                let _ = runtime()?.block_on(client.disconnect());
                return Err(format!("KCC-20 native signing/finalization failed: {error:?}"));
            }
        };

    match register_prepared_kcc20(
        signed_tx,
        entries,
        selected_inputs,
        client.clone(),
        network_id,
        family_id,
        signer.address().clone(),
        token_cell_addresses_text.split(',').map(str::trim).filter(|value| !value.is_empty())
            .map(|value| Address::try_from(value).map_err(|error| format!("Invalid KCC-20 token-cell address for prepared session: {error}")))
            .collect::<Result<Vec<_>, _>>()?,
        final_fee,
        final_mass,
    ) {
        Ok((prepared_id, txid)) => Ok((prepared_id, txid, final_fee, final_mass)),
        Err(error) => {
            let _ = runtime()?.block_on(client.disconnect());
            Err(error)
        }
    }
}


