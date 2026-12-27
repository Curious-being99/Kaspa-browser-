# Covenant signing support: verified status

This file is the release gate for covenant signing. A state decoder, witness
serializer, signer helper, finalizer helper, or adapter registry does not by
itself establish a supported spend path. Production support requires a reachable
prepare/review/submit path and authentic positive and negative consensus fixtures.

## KCC-20 reference template

| Capability | Code currently present | Verified release status |
|---|---|---|
| Canonical state encode/decode | Rust 112-byte state codec and reference-program decoder; Kotlin protocol decoder | Implemented as codecs. Codec tests are not contract conformance tests. |
| Normal transfer | Native signer generates leader, delegator, and funding scripts; normal finalizer recalculates fees and calls the Rusty-Kaspa script engine | Implementation path exists. Do not call production-verified until authentic multi-input positive/negative fixtures and CI pass. |
| Owner 0x01 (P2PKH Schnorr) | Plain BLAKE3 public-key hash and 97-byte witness construction are present | Not consensus-verified. Keep disabled for production until reference vectors and script-engine tests prove key encoding, sighash and witness semantics. |
| Owner 0x02 (P2PKH ECDSA) | Plain BLAKE3 compressed-key hash and compact-signature witness construction are present | Not consensus-verified. DER/compact format, sighash and actual contract execution require reference fixtures. |
| Owner 0x03 (P2SH owner) | Signer can select a matching P2SH locking-script input index | Not consensus-verified. Must prove that the exact co-spend, its own redeem script and its own input script execute as the reference contract requires. |
| Owner 0x04 (covenant ID) | Signer checks for a co-input carrying the requested covenant ID and emits an empty owner witness | Not consensus-verified. Presence alone is not proof of authorization; require contract execution fixtures for the exact transaction and co-input roles. |
| Borrow path / schemes 0x01–0x03 | Borrow witness construction, a transition helper, and a standalone finalizer helper exist | **Not integrated into native prepare/review/submit. Not enabled.** The finalizer currently expects other inputs to arrive pre-signed and rejects a fee mismatch rather than re-signing every input. No borrow scheme is production-verified. |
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

## Borrow-path safety requirements

The borrow signer helper does not by itself authorize a spend. A complete
implementation must derive the borrow scheme and guard from the authenticated
leader program, build the correct witness, validate all successor state and KAS
value constraints, sign every transaction input against the final transaction,
execute every input in the Rusty-Kaspa consensus script engine, and only then
register the transaction for review. Any fee/change adjustment that changes a
SIGHASH_ALL commitment requires regenerating every affected input signature.

The current standalone borrow finalizer is deliberately fail-closed when its
pre-signed non-leader inputs would become stale: it returns an error on fee
mismatch. It is not called by the native KCC-20 prepared-transaction entrypoint.
Do not route users to it or mark borrow support enabled until that integration
and its tests exist.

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
