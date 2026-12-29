# KCC-20 external indexer and reference implementation integration audit

Branch: feat/rusty-kaspa-native-consensus-v2.3.0

## External projects reviewed
- https://github.com/Manyfestation/kcc20-live
- https://kasvio.network/
- https://github.com/KaspaHUB21/Kaspa-KCC20-Indexer
- Normative baseline: https://github.com/kaspanet/kccs (final KCC-20 specification).

## What each project provides

### Manyfestation/kcc20-live
This is an Argent contract plus an offline Rust transaction example. It uses deterministic demo keys, synthetic outpoints and a synthetic covenant ID; it validates scripts locally but does not fund or submit a live transaction. Its useful integration value is the leader/delegator transfer pattern and borrowed-receive authorization example. It is not a live RPC provider, indexer, signing service, or production transaction API. Do not copy its demo keys/outpoints into wallet code.

### KaspaHUB21/Kaspa-KCC20-Indexer
This is a self-hosted, reorg-safe PostgreSQL indexer. It follows canonical covenant events from a local Rusty-Kaspa node, indexes created/spent covenant UTXOs, revealed scripts/witnesses, KCC-20 actions, holder balances and owner cells, and supports integrity checks and decoder/artifact registration.
The repository explicitly contains the indexer only: it does not provide a hosted public API, website, or production database. It requires Python 3.11+, PostgreSQL 16+, and a local Kaspa node with Borsh wRPC. Therefore this repository cannot be wired into the Android app as a public HTTP endpoint without deploying an API service in front of a separately operated indexer. Never assume kasvio.network is the hosted API for this repository.

### Existing Kascov endpoint already used by this wallet
The wallet already has a KCC-20 indexer integration on main and on this feature branch. `Kcc20IndexerConfig.INDEXER_BASE_URL` is `https://kascov.io`. `Kcc20IndexerClient` builds the address holdings route `/data/{network}/addr/{address}.json`, reads the token catalogue at `/data/{network}/tokens.json`, and queries owner transfer history at `/data/{network}/transfers?owner=...`. `Kcc20KasivoService` and `Kcc20NoteScanner` also consume the existing Kascov/KasCov endpoints. This existing integration must be reused and extended; do not add a parallel guessed Kasvio URL or replace the current endpoint. The KaspaHUB21 PostgreSQL indexer is a separate self-hosted project and is not automatically the backend for kascov.io. Its output can be integrated only after an actual deployed API contract is established.

## Compatibility findings against this wallet branch
1. Consensus authority remains the connected Kaspa node and native Rusty-Kaspa validation. An indexer may improve token catalogue, holder, activity and candidate-outpoint discovery. It must never supply trusted UTXO metadata, covenant IDs, signatures, consensus parameters, or an assertion that a transaction is valid.
2. Every candidate outpoint must be re-fetched from the same connected, synchronized wRPC node used for preparation. The returned UTXO entry (amount, script public key, DAA score, coinbase flag and covenant ID) must be the source of truth. The supplied program must authenticate against that exact entry before the native builder accepts it.
3. The existing branch has a gap: fetch_authenticated_kcc20_reference_cell_from_node creates and disconnects its own RPC client, while discover_kcc20_spend_inputs creates a different client. The JNI surface exposes discovery and standalone reference-cell verification, but the inspected JNI code does not expose the native prepare_node_selected_kcc20_reference_transfer_for_network operation. Thus the required single-client, authenticated-candidate-to-prepare JNI flow is not complete.
4. The existing branch is not yet proven to be a general KCC-20 implementation. Its pinned reference-cell verifier requires a fixed 4,031-byte program and its private 145-byte encoded reference-state representation. The finalized KCC-20 convention defines a 112-byte KCC20State record and standard transfer / transfer_delegator entrypoints, while supporting multiple KCC-2 owner and borrow schemes. The fixed template may be a deliberate deployment-specific adapter, but it must not be advertised as interoperable with arbitrary KCC-20 tokens until it consumes authenticated ABI/artifact metadata and passes the official conformance vectors.
5. Input ordering must remain outpoint-bound. Authenticated input state, successor state and program are one logical record. They must be sorted or selected as a tuple, never sorted independently. The native builder was corrected to preserve this association when ordering by outpoint (commit immediately preceding this audit file).
6. Reuse the existing Kascov client and endpoint configuration for holdings, catalogue, transfer history and candidate discovery. Extend its current parsing/scan path only where required. If the KaspaHUB21 self-hosted indexer is also desired, it needs an explicitly deployed API adapter; do not assume it backs kascov.io. All indexer outputs remain untrusted hints and must be independently re-queried through the wallet's connected node before signing.

## Required integration sequence
1. Deploy the indexer beside a synchronized local Rusty-Kaspa node and PostgreSQL. Keep credentials and database URLs server-side; do not ship them in the Android app.
2. If an app-facing API is needed, deploy a small read-only API with documented versioned schemas, network identity, canonical tip/cursor, reorg-aware pagination, rate limits and health status. This API is not supplied by the indexer repository itself.
3. Add a Kotlin read-only catalogue/activity client only after that API contract exists. Treat every response as untrusted metadata and preserve explicit loading/error/incomplete states.
4. In Rust JNI, create one connected Arc<KaspaRpcClient>; query the node for each candidate outpoint and its program; authenticate the program against the exact node-returned UTXO; then pass only native-created authenticated cell records into native preparation using that same client.
5. Derive consensus parameters from the connected node's verified network ID in Rust. Sign every token and funding input, recalculate mass/storage mass/relay fee using final witnesses, run consensus script validation, and retain the client and selected UTXO snapshot in the prepared-session registry.
6. On explicit submit, re-check the selected outpoints against the live node, broadcast through the retained session and verify node acceptance. On cancel or any prepare failure, close the retained client and destroy prepared state.
7. Run the official KCC-20 ABI/state/conformance tests and local indexer database tests. Then run Android/Rust CI and a testnet transfer before claiming end-to-end support.

## Current verification status
- A state/successor ordering defect in the native builder was corrected in the immediately preceding commit.
- No evidence was obtained in this edit that the Rust crate compiles, that JNI preparation is wired, that the self-hosted indexer is deployed, or that a live KCC-20 transaction is accepted.
- The wallet already uses `https://kascov.io`; the earlier proposed standalone Kasvio client was removed because it duplicated the existing endpoint with an unverified API route. The PostgreSQL repository is a separate self-hosted indexer without a hosted API, and the Argent demo is offline transaction guidance.