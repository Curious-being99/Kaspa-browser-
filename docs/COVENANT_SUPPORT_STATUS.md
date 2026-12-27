# Covenant signing support: verified status

This file is the release gate for covenant signing. A feature is not supported merely
because its state can be decoded, a witness can be serialized, or an adapter can be
registered.

## KCC-20

| Capability | Current status | Release rule |
|---|---|---|
| State decode/encode (145-byte layout) | Implemented in `Kcc20ReferenceProtocol`; must remain covered by guide vectors | Keep round-trip and byte-exact vectors |
| Normal transfer, owner 0x00, borrow 0x00 | Restricted implementation exists | Enable only with Rusty-Kaspa consensus-engine fixture pass |
| Owner 0x01 P2PKH Schnorr | Not enabled; prior speculative witness branch removed | Requires pinned reference-contract vectors for key hashing, sighash, witness and failure cases |
| Owner 0x02 P2PKH ECDSA | Not enabled; prior speculative witness branch removed | Requires exact ECDSA sighash/DER-or-compact encoding and engine fixtures |
| Owner 0x03 P2SH | Not enabled; prior speculative co-spend branch removed | Requires per-input redeem-script and covenant-engine fixtures |
| Owner 0x04 covenant ID | Not enabled; co-spend presence alone is insufficient authorization | Requires owning-program execution fixtures proving the co-spend authorizes this exact transaction |
| Borrow path 0x01; borrow schemes 0x01–0x03 | Not implemented/verified | Reject before signing; no inferred threshold, key, or hash-chain semantics |
| Non-zero extension commitment | Family-equality checks exist; extension execution semantics are not established | Reject until the extension program, commitment provenance, and execution fixtures are supplied |
| Mint/TokenSeed/PublicMint and other KCC-20 entries | Not established by the current guide | Unsupported; no generic transfer adapter may claim them |

The repository guide's §10 explicitly lists borrow-path spending, owner-scheme
spending 0x01–0x03, non-zero extension commitments, PublicMint/TokenSeed and
minter programs as not established. The wallet must remain fail-closed for those
paths. Partial witness construction is not evidence of consensus-valid spending. The dApp structured signing path now rejects owner schemes 0x01–0x04 until their protocol-specific fixtures and consensus-engine execution exist.

## Other covenant protocols

No universal witness format exists. Each protocol requires its own adapter, pinned
specification/deployment provenance, state decoder, authorization verifier,
per-input redeem-script authentication, continuation/output validator, and
positive plus negative consensus fixtures. Pool, curve, escrow, staking, bridge,
and other covenant programs must not be treated as KCC-20 variants.

The adapter registry is infrastructure only. An adapter without real, checked-in
fixtures and a consensus-engine test harness is not production-ready. Placeholder
adapters are prohibited.

## Mandatory admission and release gates

1. Pin the exact source specification, deployed program/template hash, network and
   version. Record provenance and source revision in the adapter.
2. Decode and authenticate each input's own previous output, covenant ID, program,
   and redeem script. Never borrow a script or metadata from another input.
3. Verify every authorization mode, including multi-input role ordering and
   protocol-specific co-spends.
4. Validate all authorized outputs, continuations, change, state transitions,
   conservation rules, payloads, and extension commitments.
5. Construct exact witness bytes using the protocol's specified push encoding.
6. Execute the fully assembled transaction against the matching Rusty-Kaspa
   consensus script engine with authentic previous-output data.
7. Include valid and invalid fixtures: wrong key, wrong script hash, missing
   co-spend, wrong input order, altered output/state, wrong extension, malformed
   witness, and boundary values.
8. Revalidate the UTXO snapshot and protocol state immediately before submission.
9. Pass Kotlin unit tests, Rust tests, Android ABI builds, and CI before enabling
   the feature flag.

A missing specification or fixture is a hard blocker, not permission to guess.
