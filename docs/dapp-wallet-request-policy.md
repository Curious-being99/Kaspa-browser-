# Kaspa Browser dApp wallet signing policy

## Universal signing boundary

There is no universal covenant witness format. The wallet uses protocol-specific adapters and never infers authorization from a P2SH hash, a public-key substring, or a protocol name supplied by an untrusted dApp.

- Standard version-0 P2PK inputs are signed only when the complete locking script exactly matches the active wallet public key.
- P2SH/covenant inputs are not passed to the generic P2PK signer.
- A fully constructed covenant unlocking script may be passed through unchanged only after its redeem script is checked against that input's P2SH commitment and the transaction is reviewed. This pass-through does not mean the wallet has independently proven covenant authorization; the protocol's adapter or a trusted protocol builder must validate its semantics.
- If the wallet is expected to construct a covenant witness or contribute a protocol-specific signature, a reviewed adapter must define the exact script/witness encoding, sighash, authorization rules, state transitions, and validation fixtures.
- Every input has its own redeem script and witness. No script, signature, ordered argument, or authorization proof may be copied from another input.
- A transaction-wide redeem script is unambiguous only when the transaction has exactly one P2SH input.
- Unknown covenant protocols, unsupported script versions, missing witness fields, and unrecognized authorization schemes fail closed before approval or broadcast.

## PSKT request contract

`signPskt({ txJsonString, options: { signInputs, redeemScripts } })`

- `signInputs` selects only inputs for which the active wallet is explicitly requested and authorized to produce a signature.
- Per-input descriptors may include a redeem script and protocol-specific data. Indexed `redeemScripts` arrays/objects are resolved by transaction input index.
- Each supplied redeem script is checked against that input's P2SH locking-script commitment.
- A protocol-built complete unlocking script must remain attached to its corresponding transaction input and must not be added to the generic key-signing set.
- The wallet preserves pre-existing signatures and unlocking scripts. It never fabricates missing redeem scripts, witness arguments, state successors, covenant identifiers, or authorization proofs.
- Missing or ambiguous data produces an actionable error naming the affected input and required field.

## KCC-20 adapter status

The current KCC-20 implementation recognizes pinned Reference, Q4, and KB template families and has a structured leader/delegator witness builder. It is not yet a complete implementation of every KCC-20 authorization path.

| KCC-20 feature | Current handling |
|---|---|
| Owner scheme 0x00, normal Schnorr path | Structured signing path, subject to template/state/continuation checks |
| Owner schemes 0x01–0x04 | Not enabled for wallet-constructed spending witnesses |
| Borrow scheme 0x00 | Normal path only |
| Borrow schemes 0x01–0x03 and borrow path 0x01 | Not enabled; do not infer or synthesize witnesses |
| Non-zero extension commitment | Not enabled for wallet-constructed spends |
| PublicMint, TokenSeed, issuer/minter programs, other compilations/layouts | Not enabled unless independently authenticated and implemented |

The KCC-20 guide in this repository explicitly identifies these paths as not covered by its verified examples. Keep the runtime checks until conformance vectors and real transaction fixtures establish each path. Creating an output with an owner scheme is not proof that spending that owner scheme is supported.

## Adding a covenant adapter

Each adapter must be independently reviewed and must:

1. Identify the protocol from authenticated deployment/template provenance, not from a caller-supplied label alone.
2. Validate every input's redeem script against its own P2SH locking script and authenticate any referenced deployment artifacts.
3. Define ownership/authorization semantics for each supported scheme.
4. Build the exact protocol unlocking script, preserving byte order, minimal-push rules, witness tags, and argument ordering.
5. Validate every continuation/successor state and its binding to the transaction outputs.
6. Calculate the protocol-required sighash and verify locally every signature the wallet creates.
7. Handle multiple inputs of the same and different covenant families without mixing their witnesses.
8. Reject unsupported modes before user approval; never fall back to generic P2PK signing.
9. Include golden byte fixtures, negative/mismatch fixtures, multi-input fixtures, and testnet end-to-end submission tests.

## Other covenant families

Other covenant protocols are not automatically supported by the KCC-20 adapter. They require their own authenticated adapters or a complete protocol-built unlocking script for safe pass-through. An unknown covenant must not be treated as a KCC-20 covenant or as P2PK.

Kasplex/Igra EVM dApps also require a separate EVM account and signing/provider implementation; Kaspa PSKT signing does not provide EIP-1193 compatibility.

## Release gate

Do not describe the wallet as universally covenant-compatible until each advertised adapter passes its conformance suite, multi-P2SH tests, Android build/tests, and testnet transaction tests. Node acceptance is necessary but does not replace local protocol validation.
