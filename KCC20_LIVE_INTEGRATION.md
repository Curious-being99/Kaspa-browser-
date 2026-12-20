# KCC-20 live wallet integration

This document records the production boundary between the KCC-20 references used by this wallet. It is intentionally explicit about which source is authoritative for each operation.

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

Kasvio metadata is not proof that an input is currently unspent. It must never supply the final spendable UTXO set, authenticated covenant program, transaction UTXO entries, signatures or consensus result. Those come from the selected public Kaspa wRPC node and native verification.

## Required native KCC-20 prepare lifecycle

The Android/JNI boundary must pass only user intent (network, recipient, token family/covenant ID, exact token amount, and optional borrow witness choice). The native Rust layer must perform the following operations in order:

1. Resolve token display metadata from Kasvio, but independently verify the token identity against the selected network and canonical KIP-20 covenant ID.
2. Resolve the token's published KCC-1/KCC-2/KCC-20 Program ABI artifact and its provenance. Verify the artifact digest, template/program hash, entrypoint names, state offsets, owner schemes, borrow schemes and input/output limits. Never trust a ticker or token name as an identity.
3. Query current UTXOs from the selected public wRPC node. For every candidate token cell, obtain the actual node UTXO entry and revealed covenant program/witness data needed to reconstruct its state. Authenticate the program and decode the KCC-20 state from the authenticated ABI. Reject unknown templates, unsupported ABI revisions, mismatched family IDs and ambiguous cells.
4. Select token inputs and ordinary KAS funding inputs natively. Keep token inputs ordered according to the artifact's leader/delegator rules. Verify maturity, outpoint, script public key, amount, DAA score and covenant ID against the synchronized native UTXO context.
5. Build recipient and continuation outputs from the verified ABI. Preserve the 112-byte KCC-20 state semantics, owner scheme, borrow policy and extension commitment. Enforce token conservation and the artifact's declared input/output bounds.
6. Build the transaction with real UTXO entries. Sign every input using the owner authorization scheme declared for that specific cell. The default p2pk-schnorr scheme is not a substitute for schemes 0x01-0x04; unsupported schemes must fail closed rather than be signed with the wallet key.
7. Recalculate compute, transient and storage mass after the final unlocking scripts are installed. Iterate fee/change calculation until stable, respecting relay minimums and covenant storage requirements.
8. Execute every populated input with the Rusty-Kaspa consensus script engine and covenant context. Any script failure aborts prepare. Node mempool acceptance remains a separate required check at submission.
9. Store the fully signed transaction, exact UTXO snapshot, network ID, artifact digest, transaction ID and review summary in a short-lived native session. JNI returns only a session handle and display-safe summary; it must not return private keys.
10. On submit, recheck the session, network and input snapshot, then submit through public wRPC. Report success only after the node returns the matching transaction ID. If the response is ambiguous, query the transaction/mempool state before retrying.
11. On cancel or expiry, zeroize session-owned sensitive material and discard the prepared transaction. A cancelled or expired handle must never be submitted.

## JNI contract

Expose distinct native operations for:

- `nativePrepareKcc20Transfer(...): PreparedKcc20Review`
- `nativeGetPreparedKcc20Review(handle): PreparedKcc20Review`
- `nativeSubmitPreparedKcc20(handle): BroadcastResult`
- `nativeCancelPreparedKcc20(handle): Boolean`

These are target API names for the integration, not a claim that they already exist. The Kotlin caller must not assemble covenant scripts, select UTXOs, calculate consensus fees, sign inputs, execute scripts or broadcast independently.

## Safety rule

Do not bridge the offline Manyfest demo directly into production, do not treat Kasvio/indexer responses as consensus truth, and do not claim a complete KCC-20 transfer until the native prepare, review, submit and cancel paths are implemented and exercised against a real testnet node with non-demo UTXOs and keys.
