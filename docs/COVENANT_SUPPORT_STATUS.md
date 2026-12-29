# Covenant signing support: verified status

This file is the release gate for covenant signing. A state decoder, witness
serializer, signer helper, finalizer helper, or adapter registry does not by
itself establish a supported spend path. Production support requires a reachable
prepare/review/submit path and authentic positive and negative consensus fixtures.

## KCC-20 reference template

| Capability | Code currently present | Verified release status |
|---|---|---|
| Canonical state encode/decode | Rust 112-byte state codec and reference-program decoder; Kotlin protocol decoder | Implemented as codecs. Codec tests are not contract conformance tests. |
| Normal transfer | Native signer generates leader, delegator, and funding scripts; `sign_reprice_and_validate_reference_transfer` recalculates fees, re-signs all inputs, and calls `execute_kcc20_transaction_scripts` (Rusty-Kaspa v2.3.0 script engine with `CovenantsContext`) | Implementation path exists and is guarded by the Rusty-Kaspa script engine check. Do not call production-verified until authentic multi-input positive/negative fixtures and CI pass. |
| Owner 0x00 (P2PK Schnorr) | Accepted by `Kcc20Deployment::supported_owner_schemes` (`vec![0x00, 0x01, 0x02, 0x03, 0x04]`) and signed in `NativeKaspaSigner::kcc20_owner_witness` as a 65-byte `SIGHASH_ALL` Schnorr signature payload | Accepted in native transfer and guarded by `execute_kcc20_transaction_scripts`. Production status still requires checked-in consensus fixtures. |
| Owner 0x01 (P2PKH Schnorr) | Accepted by `Kcc20Deployment::supported_owner_schemes`; `NativeKaspaSigner::kcc20_owner_witness` hashes the x-only pubkey with BLAKE3 and constructs a 97-byte witness (`xonly || sig65`) | Accepted in native transfer and guarded by `execute_kcc20_transaction_scripts`. Not consensus-verified until reference vectors and script-engine tests confirm key encoding, sighash, and witness semantics. |
| Owner 0x02 (P2PKH ECDSA) | Accepted by `Kcc20Deployment::supported_owner_schemes`; `NativeKaspaSigner::kcc20_owner_witness` hashes the compressed SEC1 pubkey with BLAKE3 and constructs a 98-byte witness (`pubkey33 || compactSig64 || 0x01`) | Accepted in native transfer and guarded by `execute_kcc20_transaction_scripts`. Requires reference fixtures confirming compact/DER format, sighash, and contract execution. |
| Owner 0x03 (P2SH owner) | Accepted by `Kcc20Deployment::supported_owner_schemes`; `NativeKaspaSigner::kcc20_owner_witness` locates a co-input whose version-0 `scriptPubKey` equals `OP_BLAKE3 <32-byte owner> OP_EQUAL` and emits its one-byte input index | Accepted in native transfer and guarded by `execute_kcc20_transaction_scripts`. Requires fixtures proving the co-spend, redeem script, and input script execute as the reference contract requires. |
| Owner 0x04 (covenant ID) | Accepted by `Kcc20Deployment::supported_owner_schemes`; `NativeKaspaSigner::kcc20_owner_witness` verifies a co-input carries the requested `covenant_id` and emits an empty owner witness | Accepted in native transfer and guarded by `execute_kcc20_transaction_scripts`. Presence alone is not proof of authorization; requires contract execution fixtures for the exact transaction and co-input roles. |
| Borrow path / schemes 0x01–0x03 | `sign_reprice_and_validate_borrow_transfer` (in `kcc20.rs`), `prepare_node_selected_kcc20_borrow_transfer_from_discovery` (in `native_wallet.rs`), JNI export `nativePrepareKcc20Borrow` (in `lib.rs`), and Kotlin wrapper `CryptoUtils.prepareKcc20BorrowNative` exist | **Not reachable from any UI screen. Not enabled.** No Compose screen or ViewModel calls `prepareKcc20BorrowNative`. No borrow scheme is production-verified. |
| KAA rotating key module (`kaspawallet-signer/src/kaa.rs`) | Provides standalone secp256k1 ECDSA key generation, BLAKE3 commitment, and digest signing/verification primitives (`KaaEcdsaKey`, `verify_rotation_authorization`) | **Not reachable from any UI screen. Not enabled.** `kaa.rs` has no JNI export in `lib.rs` and no Kotlin callers anywhere in `app/src/main/java/`. |
| Extension commitments | Normal transition validation checks that the commitment is unchanged across inputs and outputs | Equality/preservation only. No extension-specific execution or commitment-provenance verification is implemented. Non-zero commitments must not be described as extension support. |
| PublicMint, TokenSeed and other KCC-20 actors | No complete production adapters established by this wallet | Unsupported until each actor has pinned deployment provenance, an adapter, and positive/negative consensus fixtures. |

### Fail-closed enforcement in the normal transfer path

The native Rust normal-transfer validator now rejects any input or successor
state with a non-zero borrow scheme, and rejects any non-zero extension
commitment because the normal path has no borrow authorization or extension
executor. This prevents those states from being spent through ordinary owner
authorization. These checks do not implement borrow schemes or extensions and
must not be described as such. The dedicated borrow finalizer remains outside
the native prepared-transaction flow.

### Owner schemes and Rusty-Kaspa script engine guard

Native KCC-20 transfer code (`kaspawallet-signer/src/kcc20.rs` and
`kaspawallet-signer/src/native_signer.rs`) accepts owner schemes `0x00`
(P2PK Schnorr), `0x01` (P2PKH Schnorr), `0x02` (P2PKH ECDSA), `0x03`
(P2SH owner), and `0x04` (covenant ID). After signing and fee convergence,
`sign_reprice_and_validate_reference_transfer`,
`sign_reprice_and_validate_borrow_transfer`, and
`validate_signed_reference_transfer_for_deployment` all invoke
`execute_kcc20_transaction_scripts`, which executes every populated input
through the Rusty-Kaspa v2.3.0 `TxScriptEngine` with `CovenantsContext`.
This check is a local script-execution guard; it does not replace node
mempool validation (maturity, sequence locks, mass commitment, and live
UTXO state) or checked-in consensus fixtures.

### Unreachable modules (borrow bridge and KAA)

- **Borrow bridge:** `CryptoUtils.nativePrepareKcc20Borrow` /
  `CryptoUtils.prepareKcc20BorrowNative` bridges through
  `Java_com_example_network_CryptoUtils_nativePrepareKcc20Borrow` in
  `kaspawallet-signer/src/lib.rs` to
  `prepare_node_selected_kcc20_borrow_transfer_from_discovery` in
  `kaspawallet-signer/src/native_wallet.rs`, which calls
  `sign_reprice_and_validate_borrow_transfer`. No screen or ViewModel in
  the app invokes `prepareKcc20BorrowNative`, so the borrow path is not
  reachable from any user screen.
- **KAA module:** `kaspawallet-signer/src/kaa.rs` contains standalone
  ECDSA key/commitment/signing primitives only. It has no JNI export in
  `kaspawallet-signer/src/lib.rs` and no Kotlin references anywhere in
  `app/src/main/java/`, so it is not reachable from any user screen.

Do not route users to either module or mark borrow or KAA support enabled
until full UI integration, pinned specifications, and positive/negative
consensus fixtures exist.

### Extension safety requirements

The reference actor's opaque commitment equality rule is not an extension
execution engine. Preserve the commitment exactly where the contract requires
it, but do not infer extension behavior from the commitment bytes. An extension
may be enabled only when its own protocol specification defines the commitment
preimage, provenance/authentication, state transition and execution semantics,
and those rules have matching valid and invalid consensus fixtures. Otherwise
reject the extension-specific operation.

## Other covenant protocols

No universal witness format exists. The Kotlin covenant adapter registry is
infrastructure only; the dApp PSKT signing path does not currently dispatch
through it, and no complete production adapter set is registered. A protocol
adapter must have its own pinned specification/deployment provenance, state
decoder, authorization verifier, per-input redeem-script authentication,
continuation/output validator, and positive plus negative consensus fixtures.
Pool, curve, escrow, staking, bridge and other covenant programs must not be
treated as KCC-20 variants.

## Multi-input release gate

The normal KCC-20 finalizer has code to sign token leader, token delegator and
funding inputs, recalculate the fee, and execute the assembled transaction's
scripts. That code is not a substitute for checked-in end-to-end fixtures.
There is no verified claim here that multi-input covenant transactions have
passed consensus. Required cases include:

- Multiple token inputs with independently authenticated programs and outpoints.
- Multiple P2SH inputs, each using its own redeem script and matching its own
  P2SH commitment.
- Mixed covenant and ordinary funding inputs.
- Correct leader/delegator ordering and owner co-spend behavior.
- Valid transactions accepted by the Rusty-Kaspa consensus engine.
- Invalid key, script hash, co-spend, input order, output/state, extension,
  witness and boundary cases rejected by that engine.

## Mandatory admission and release gates

1. Pin the exact source specification, deployed program/template hash, network,
   version and artifact provenance.
2. Authenticate each input's own previous output, covenant ID, program and
   redeem script. Never reuse a script or metadata from another input.
3. Verify every authorization mode, including multi-input role ordering and
   protocol-specific co-spends.
4. Validate all authorized outputs, continuations, change, state transitions,
   conservation rules, payloads and extension commitments.
5. Construct exact witness bytes using the protocol's specified push encoding.
6. Execute the fully assembled transaction against the matching Rusty-Kaspa
   consensus script engine with authentic previous-output data.
7. Include valid and invalid fixtures for all supported paths.
8. Revalidate the UTXO snapshot and protocol state immediately before submission.
9. Pass Rust tests, Kotlin tests, Android ABI builds and CI before enabling the
   feature.

A missing specification, integration path, or fixture is a hard blocker, not
permission to guess.
