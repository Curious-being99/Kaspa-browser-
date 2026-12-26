# KCC-20 live wallet integration

This document records the production boundary between KCC-20 reference sources and the wallet. The wallet transaction transport target is the same REST architecture used by `main`: REST for live network data and signed-transaction submission, with native Rust responsible for validation, construction, signing and consensus checks. A REST migration is not complete until the API supplies every field needed for covenant verification and authentic DAA-based maturity checks.

## Reference sources and their limits

### `Manyfestation/kcc20-live`

The repository is a useful Rust/Argent transaction and covenant example, but its checked-in executable is explicitly offline: it uses deterministic demo keys, synthetic outpoints and a synthetic covenant ID, and does not fund or submit a transaction. Do not copy its demo keys, demo outpoints, covenant ID, or offline transaction report into the Android wallet. Use it to compare the Argent entrypoint and witness layout only.

### `KaspaHUB21/Kaspa-KCC20-Indexer`

This repository is a local-first indexer, not a hosted public API. Its live follower expects a local Rusty-Kaspa node with Borsh wRPC and PostgreSQL. It can be used by an operator to build and validate an index, but the wallet must not assume that this repository supplies a public endpoint or use indexer projections as spend authorization.

### Kasvio

Kasvio's documented address-scoped holdings endpoint is:

`GET /api/kcc20/v1/addresses/{address}/tokens?limit=100`

Its hash-addressed image endpoint is:

`GET /api/kcc20/v1/images/{sha256}`

Use address-scoped results for progressive token discovery and display metadata only. Treat the response as untrusted until its network, address, owner, covenant/family identity, reference revision, template/program hash and token decimals have been checked. Follow opaque cursors with bounded pagination and duplicate detection. A timeout, rate limit, malformed response or later-page failure is an incomplete lookup, never a zero balance.

Kasvio metadata and indexer projections are not proof that an input is currently unspent. They must never supply spend authorization, transaction UTXO entries, signatures or a consensus result.

## REST migration audit — PR #176

The current native wallet implementation is mixed, not fully REST-only:

- Ordinary KAS has a REST snapshot path for `/info/blockdag` and `/addresses/{address}/utxos`, plus REST transaction submission.
- The same native module still creates `KaspaRpcClient`, resolves wRPC endpoints and starts `UtxoProcessor` sessions.
- KCC-20 reference-cell lookup/authentication, token and funding UTXO discovery, maturity filtering, pre-submit outpoint revalidation and prepared-session state still depend on wRPC.
- KCC-20 prepared submission already calls the REST transaction endpoint, but its session retains an RPC client and performs its final live-input check through RPC. That is not a REST-only lifecycle.
- The REST UTXO parser copies a `covenantId` when the response includes it. This field alone does not reveal or authenticate the covenant program, its deployment provenance, reference revision or ABI.
- The current REST DAA parser accepts a positive `virtualDaaScore`; its network-name check is optional and does not distinguish testnet-10 from testnet-11. This is insufficient as the complete KCC-20 network/DAA validation boundary.

### REST data contract that must be proven before KCC-20 migration

For each selected network (mainnet, testnet-10 and testnet-11), verify against actual live REST responses and fixtures that the data source provides, or can authoritatively resolve:

1. Exact network identity, not merely a generic `testnet` label.
2. A valid current `virtualDaaScore` from `/info/blockdag`; reject missing, zero, malformed or wrong-network values. Do not substitute blue score for DAA score.
3. Every UTXO's outpoint, amount, script public key and version, block DAA score, coinbase flag, address and covenant ID where applicable. Missing covenant metadata must fail closed for a token cell; do not infer it from a ticker, indexer balance or caller-supplied value.
4. The authenticated reference/deployment artifact and program bytes needed to verify the exact P2SH script, covenant ID, program/template digest and ABI revision. A REST UTXO row containing only an outpoint and covenant ID is not sufficient evidence of the program.
5. A reliable way to re-fetch the exact selected outpoints immediately before submission and compare all consensus-relevant fields with the prepared snapshot.

If the public REST API cannot provide the reference program or the necessary covenant metadata, do not silently keep wRPC as a fallback and do not pretend REST alone authenticated the cell. Identify and implement an explicit, independently verifiable artifact/reference-data source, then bind its digest to the REST node's UTXO record. The indexer may help discover candidates or display history; it is never the signing trust boundary.

### DAA and maturity rules

Native Rust must parse and validate the selected network's DAA response and use the verified DAA score with Rusty-Kaspa's official maturity rules. The DAA score must not come from Kotlin, a user-supplied argument, an indexer projection or a fallback blue score. Reject a response with ambiguous network identity, stale/inconsistent data, or missing DAA. Revalidate the selected inputs and their maturity immediately before submission using a fresh REST snapshot and the same network identity.

## Required native KCC-20 prepare lifecycle

The Android/JNI boundary must pass only user intent (network, recipient, token family/covenant ID, exact token amount, and optional borrow witness choice). Native Rust must perform the following operations in order:

1. Resolve token display metadata from Kasvio, but independently verify the token identity against the selected network and canonical KIP-20 covenant ID.
2. Resolve the token's published KCC-1/KCC-2/KCC-20 Program ABI artifact and its provenance. Verify the artifact digest, template/program hash, entrypoint names, state offsets, owner schemes, borrow schemes and input/output limits. Never trust a ticker or token name as an identity.
3. Obtain the selected network's current UTXOs through REST and authenticate every candidate against the exact outpoint, address, script public key, amount, block DAA score and covenant ID. Obtain the reference program from a verifiable artifact/reference source and authenticate its digest and P2SH/covenant binding in native Rust. Reject unknown templates, unsupported ABI revisions, mismatched family IDs and ambiguous cells.
4. Obtain and validate the selected network's current virtual DAA score from REST. Use official Rusty-Kaspa maturity rules; reject incomplete or inconsistent network/DAA data.
5. Select token inputs and ordinary KAS funding inputs natively. Keep token inputs ordered according to the artifact's leader/delegator rules. Verify maturity, outpoint, script public key, amount, DAA score and covenant ID against the authenticated REST snapshot.
6. Build recipient, continuation and change outputs from the verified ABI. Preserve the 112-byte KCC-20 state semantics, owner scheme, borrow policy and extension commitment. Enforce token conservation and the artifact's declared input/output bounds. Successor outputs are an independent ordered collection; do not assume one successor per input.
7. Build the transaction with real UTXO entries. Sign every input using the owner authorization scheme declared for that specific cell. The default p2pk-schnorr scheme is not a substitute for schemes 0x01-0x04; unsupported schemes must fail closed rather than be signed with the wallet key.
8. Recalculate compute, transient and storage mass after the final unlocking scripts are installed. Iterate fee/change calculation until stable, respecting relay minimums and covenant storage requirements.
9. Execute every populated input with the Rusty-Kaspa consensus script engine and covenant context. Any script failure aborts prepare. Node mempool acceptance remains a separate required check at submission.
10. Store the fully signed transaction, exact REST UTXO snapshot, network ID, validated DAA score, artifact digest, transaction ID and review summary in a short-lived native session. JNI returns only a session handle and display-safe summary; it must not return private keys or transaction-signing authority.
11. On explicit submit, re-fetch the selected inputs through REST, compare every consensus-relevant field, revalidate network and DAA/maturity, then submit the already-signed transaction through the selected network's REST endpoint. Report success only when the returned transaction ID matches the locally computed ID and the node's acceptance result is confirmed. An ambiguous response must be reconciled before retrying.
12. On cancel or expiry, zeroize session-owned sensitive material and discard the prepared transaction. A cancelled or expired handle must never be submitted.

## JNI contract

Expose distinct native operations for:

- `nativePrepareKcc20Transfer(...): PreparedKcc20Review`
- `nativeGetPreparedKcc20Review(handle): PreparedKcc20Review`
- `nativeSubmitPreparedKcc20(handle): BroadcastResult`
- `nativeCancelPreparedKcc20(handle): Boolean`

These are target API names for the integration, not a claim that they already exist. Kotlin must not assemble covenant scripts, select UTXOs, calculate consensus fees, sign inputs, execute scripts or broadcast independently.

## Completion gates

PR #176 is not complete until all of the following are true:

- No KCC-20 discovery, authentication, funding selection, maturity, revalidation or prepared-session code opens or retains a wRPC client.
- Mainnet, testnet-10 and testnet-11 each use the correct REST endpoint and exact network validation.
- Live REST fixtures prove the full UTXO metadata contract; separate authenticated artifacts prove reference-program provenance and covenant binding.
- DAA parsing and maturity tests cover missing, malformed, wrong-network, stale/inconsistent and valid responses.
- The prepared session retains the exact REST snapshot and artifact digest, and submission performs a fresh REST revalidation with no wRPC fallback.
- Native prepare/review/submit/cancel tests preserve recipient, continuation and change successor rules and verify all-input signing, fee/mass convergence and consensus script execution.
- Real testnet integration tests use non-demo UTXOs and keys, confirm node acceptance and matching transaction ID, and verify that cancellation/expiry cannot broadcast.
- The full Rust and Android test suites pass; CI failures caused by dependency throttling are distinguished from source/test failures.

## Safety rule

Do not bridge the offline Manyfest demo directly into production, do not treat Kasvio/indexer responses as consensus truth, and do not claim a complete KCC-20 transfer until the REST data contract, native prepare/review/submit/cancel lifecycle and real testnet behavior have all been verified.
