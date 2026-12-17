//! Native, cursor-safe access to the official Rusty-Kaspa v2.3.0 UTXO RPCs.
//!
//! Address scans require `--utxoindex`. Covenant scans additionally require
//! `--covenant-index`. Cursors are opaque protocol values and are passed back
//! unchanged. Any RPC error or safety-cap breach fails the scan; partial results
//! are never returned as a complete wallet balance.

use std::collections::HashSet;

use kaspa_rpc_core::{
    api::rpc::RpcApi,
    prelude::{
        GetUtxosByAddressesV2Response, GetUtxosByCovenantIdsResponse, RpcAddress,
        RpcGetUtxosByAddressesCursor, RpcGetUtxosByCovenantIdsCursor, RpcHash,
        RpcScriptPublicKey, RpcTransactionOutpoint, RpcUtxosByAddressesEntry,
        RpcUtxosByCovenantIdsEntry,
    },
};

pub const DEFAULT_PAGE_LIMIT: usize = 1_000;
pub const MAX_PAGE_LIMIT: usize = 5_000;
pub const MAX_PAGES_PER_SCAN: usize = 10_000;
pub const MAX_UTXOS_PER_SCAN: usize = 1_000_000;

fn validate_limit(limit: usize) -> Result<(), String> {
    if !(1..=MAX_PAGE_LIMIT).contains(&limit) {
        return Err(format!("UTXO page limit/budget must be between 1 and {MAX_PAGE_LIMIT}"));
    }
    Ok(())
}

/// Fetch all address UTXOs using the node's official address-v2 cursor endpoint.
pub async fn get_all_utxos_by_addresses<C: RpcApi>(
    client: &C,
    addresses: Vec<RpcAddress>,
    from_daa_score: Option<u64>,
    to_daa_score: Option<u64>,
    page_limit: usize,
) -> Result<Vec<RpcUtxosByAddressesEntry>, String> {
    validate_limit(page_limit)?;
    if addresses.is_empty() {
        return Ok(Vec::new());
    }

    let mut cursor: Option<RpcGetUtxosByAddressesCursor> = None;
    let mut previous_cursor: Option<RpcGetUtxosByAddressesCursor> = None;
    let mut seen_outpoints: HashSet<String> = HashSet::new();
    let mut entries = Vec::new();

    for _ in 0..MAX_PAGES_PER_SCAN {
        let page: GetUtxosByAddressesV2Response = client
            .get_utxos_by_addresses_v2(
                addresses.clone(),
                from_daa_score,
                to_daa_score,
                cursor.clone(),
                Some(page_limit),
            )
            .await
            .map_err(|e| format!("Address UTXO query failed (node requires --utxoindex): {e}"))?;

        for entry in page.entries {
            // Use the stable Debug representation as the deduplication key so this
            // helper does not depend on RpcTransactionOutpoint implementing Hash.
            // Keep `entry` intact for the returned page data.
            if seen_outpoints.insert(format!("{:?}", entry.outpoint)) {
                entries.push(entry);
                if entries.len() > MAX_UTXOS_PER_SCAN {
                    return Err("Address UTXO scan exceeded safety cap; continue with explicit page requests".into());
                }
            }
        }

        match page.next_cursor {
            None => return Ok(entries),
            Some(next) if Some(&next) == cursor.as_ref() || Some(&next) == previous_cursor.as_ref() => {
                return Err("Repeated address UTXO cursor; refusing to report an incomplete scan".into());
            }
            Some(next) => {
                previous_cursor = cursor;
                cursor = Some(next);
            }
        }
    }

    Err("Address UTXO scan exceeded maximum page count; result is incomplete".into())
}

/// Fetch all UTXOs for covenant IDs using the optional official covenant index.
/// Requires a node started with both `--utxoindex` and `--covenant-index`.
pub async fn get_all_utxos_by_covenant_ids<C: RpcApi>(
    client: &C,
    covenant_ids: Vec<RpcHash>,
    script_public_keys: Vec<RpcScriptPublicKey>,
    from_daa_score: Option<u64>,
    to_daa_score: Option<u64>,
    budget: usize,
) -> Result<Vec<RpcUtxosByCovenantIdsEntry>, String> {
    validate_limit(budget)?;
    if covenant_ids.is_empty() {
        return Ok(Vec::new());
    }

    let mut cursor: Option<RpcGetUtxosByCovenantIdsCursor> = None;
    let mut previous_cursor: Option<RpcGetUtxosByCovenantIdsCursor> = None;
    let mut seen_outpoints: HashSet<RpcTransactionOutpoint> = HashSet::new();
    let mut entries = Vec::new();

    for _ in 0..MAX_PAGES_PER_SCAN {
        let page: GetUtxosByCovenantIdsResponse = client
            .get_utxos_by_covenant_ids(
                covenant_ids.clone(),
                script_public_keys.clone(),
                from_daa_score,
                to_daa_score,
                cursor.clone(),
                Some(budget),
            )
            .await
            .map_err(|e| format!("Covenant UTXO query failed (requires --utxoindex --covenant-index): {e}"))?;

        for entry in page.entries {
            if seen_outpoints.insert(entry.outpoint) {
                entries.push(entry);
                if entries.len() > MAX_UTXOS_PER_SCAN {
                    return Err("Covenant UTXO scan exceeded safety cap; continue with explicit page requests".into());
                }
            }
        }

        match page.next_cursor {
            None => return Ok(entries),
            Some(next) if Some(&next) == cursor.as_ref() || Some(&next) == previous_cursor.as_ref() => {
                return Err("Repeated covenant UTXO cursor; refusing to report an incomplete scan".into());
            }
            Some(next) => {
                previous_cursor = cursor;
                cursor = Some(next);
            }
        }
    }

    Err("Covenant UTXO scan exceeded maximum page count; result is incomplete".into())
}
