# KCC-20 indexer and implementation audit

Audit date: 2026-12-20

## External repositories reviewed

- `Manyfestation/kcc20-live`: https://github.com/Manyfestation/kcc20-live
  - Reviewed `contracts/kcc20.ag`, `src/bin/kcc20/main.rs`, and `README.md`.
  - This is explicitly an offline Argent example. Its README says it uses deterministic demo keys, synthetic outpoints and a synthetic covenant ID, and does not fund or submit a transaction. It is useful for studying the contract's witness intent, not as a live wallet/broadcast implementation.
  - The example pins a Rusty-Kaspa revision independently of this wallet's v2.3.0 tag. Do not copy transaction types across revisions without a compatibility/conformance test.

- `KaspaHUB21/Kaspa-KCC20-Indexer`: https://github.com/KaspaHUB21/Kaspa-KCC20-Indexer
  - Pinned audit revision: `6b313f6d426c49df07956e40f1f60861ded73b19` (main at audit time).
  - This is a local-first Python/PostgreSQL indexer. It follows a local Kaspa node over Borsh wRPC and stores canonical covenant activity, UTXO transitions, decoded token projections and reorg rollback.
  - Its README explicitly says it does not include a website, public API, hosted database or deployment-specific web configuration. Therefore the Android app cannot call it as an HTTP service today. Do not invent REST endpoints or connect the wallet to its PostgreSQL database directly.
  - The inspected `covenant_indexer/kcc20.py` decodes a legacy compact state layout (owner bytes at 2..34, identifier type at 35, amount at 37..45, minter byte at 46) and recognizes identifier types 0..2. That is not the final KCC-20 state/owner model (112-byte KCC-20 state; owner schemes 0x00..0x04; borrow schemes 0x00..0x03). Treat its KCC-20 token projections as legacy/unverified for final-standard assets until the indexer maintainer updates the decoder and supplies conformance vectors. Its general covenant history feed may still be useful independently.
  - The indexer can be run separately using its documented commands: create a Python 3.11+ venv, install `.[live]`, configure `.env` with a local node Borsh wRPC URL and PostgreSQL database, then run `covenant-indexer init`, `covenant-indexer run`, `status`, and `check`. Keep `.env` local and never commit it.

- `kasvio.network`: https://kasvio.network/
  - Treat any hosted explorer/API as a read-only discovery source. It is not a consensus authority and must not supply signatures, authenticated UTXO entries, transaction fees, consensus parameters or broadcast acceptance.

- Final protocol/reference sources:
  - KCC-20 final specification: https://github.com/kaspanet/kccs/blob/main/kcc-0020.md
  - Current Argent reference implementation: https://github.com/argent-lang/kcc20-reference
  - Kaspa documentation: https://docs.kaspa.org/programmability/kccs/kcc20

## Findings against this wallet branch

### What is present in the inspected code

- `kaspawallet-signer/src/kcc20.rs` defines a KCC-20 state model with amount, owner, owner scheme, borrow scheme, borrow guard and extension commitment; it validates owner schemes 0..4 and borrow schemes 0..3.
- The module has canonical state encode/decode helpers, covenant/program authentication abstractions, and a finalization routine that recalculates fees and validates transaction scripts.
- `native_signer.rs` contains owner witness branches for P2PK Schnorr, P2PKH Schnorr, P2PKH ECDSA, P2SH authority-input and covenant-ID authority, plus funding-input signing.
- Borrow signing has a separate helper for amount-threshold, Schnorr-signature and hash-chain paths.
- The native wallet has wRPC UTXO discovery and a prepared-transaction registry for review/submit lifecycle work.

### Blocking conformance/integration gaps

1. **Do not treat the offline `kcc20-live` demo as live broadcast proof.** It does not broadcast and uses synthetic chain data.
2. **Do not use the indexer's current KCC-20 decoder as a final-standard wallet source.** Its inspected state layout and owner identifiers do not match final KCC-20. Keep its output informational until the decoder is upgraded and verified against official fixtures.
3. **The indexer has no HTTP API in the pinned revision.** A real app integration requires a separately designed, authenticated, read-only API (or an explicit Kasvio API contract) and must not imply one exists.
4. **The native finalizer must be checked for every authorization mode.** In the inspected `sign_reprice_and_validate_reference_transfer` path, the leader is currently assembled with the normal transfer path. The borrow helper exists separately; that alone does not prove borrow mode is connected to this finalizer. Add explicit mode selection from authenticated state and test all borrow schemes.
5. **Every owner scheme needs independent vectors.** The presence of branches in `kcc20_owner_witness` is not proof of successful consensus execution. P2SH authority-index semantics and covenant-ID authority must be tested against the exact official contract ABI and VM.
6. **Reference artifact provenance must be a real trust decision.** A locally pinned program suffix/hash is not a substitute for verifying the official deployment artifact, template hash and covenant lineage. The artifact trust store must be configured with a real trusted manifest/root.
7. **Final transaction preparation remains native-only.** Node-returned UTXO entries, authenticated reference programs, network-derived consensus params, sighashes, signatures, final fee/mass and script execution must all remain in Rust. Indexer/Kasvio data can help locate candidates, but every spendable outpoint must be re-fetched and verified against the connected node before signing.

## Safe integration boundary

The indexer is an optional companion service for token history, holders and analytics. It is not part of the signing trust boundary:

```
Local Kaspa node (Borsh wRPC)
  |                         |
  v                         v
Indexer + PostgreSQL     Native Rust wallet
  |                         |
  v                         v
Read-only token/history   Re-fetch exact UTXOs
display                   Authenticate artifact + state
                            Build/sign/execute
                            Review -> user approval
                            Submit via same live wRPC
```

Do not make indexer/Kasvio balances authoritative for transaction construction. Before displaying final-standard balances from this indexer, update its decoder to the final 112-byte state and owner/borrow schemes, then run official KCC-20 fixtures plus reorg and node-reconciliation tests.

## Required verification before claiming complete

- [ ] Official KCC-20 state byte-for-byte fixtures (112 bytes) pass.
- [ ] Program artifact, template hash, P2SH commitment and covenant-ID lineage are authenticated.
- [ ] All five owner schemes pass positive and negative consensus tests.
- [ ] All four borrow schemes pass positive and negative consensus tests.
- [ ] Every token leader, token delegator and funding input is signed after final outputs are fixed.
- [ ] Fee/mass/storage-mass convergence re-signs every affected input and consensus execution passes.
- [ ] Prepared session retains the same RPC client and exact node-selected UTXOs through review and submit.
- [ ] UTXOs are revalidated immediately before submit; node acceptance is checked from the live wRPC response.
- [ ] Indexer decoder matches the final standard, passes official fixtures and survives reorg rollback/rebuild.
- [ ] A read-only API contract exists before Android consumes indexer data.
- [ ] Rust/JNI/Android CI and live testnet transaction tests pass.

This audit intentionally distinguishes code that exists from behavior that has been built, executed and verified. No live KCC-20 broadcast is claimed by this document.
