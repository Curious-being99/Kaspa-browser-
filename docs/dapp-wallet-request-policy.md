# Kaspa Browser dApp wallet signing policy

## Signing model

The wallet separates ordinary key signing from covenant witness construction.

- Standard version-0 P2PK inputs are signed only when the complete locking script exactly matches the active wallet public key.
- Covenant/P2SH inputs are never treated as ordinary P2PK inputs and are never signed by guessing from a public-key substring.
- A dApp may provide a complete protocol-built unlocking script for a covenant input. The wallet preserves it byte-for-byte and validates the input's P2SH commitment before review/submission.
- If the wallet must contribute a signature or construct part of a covenant witness, the request must identify a supported protocol adapter and provide that protocol's required, authenticated witness data. Unknown covenant protocols are rejected with an explicit unsupported-witness error.
- Each P2SH input is resolved independently by transaction input index/outpoint. A redeem script or witness from one input must never be reused for another.
- A transaction-wide redeem script is accepted only when there is exactly one P2SH input.
- The wallet never fabricates redeem scripts, ordered arguments, state successors, covenant IDs, or authorization proofs.

## dApp PSKT request contract

`signPskt({ txJsonString, options: { signInputs, redeemScripts } })`

- `signInputs` selects only the inputs for which the active wallet is expected to produce a key signature.
- Each selected entry may carry its own `redeemScript` and protocol-specific witness descriptor.
- `redeemScripts` may be an array or an object keyed by transaction input index. Every supplied script is checked against that input's P2SH locking-script commitment.
- Covenant inputs whose complete unlocking script is already constructed by the protocol must remain in the transaction's input `signatureScript`; they must not be added to `signInputs` unless a compatible protocol adapter explicitly handles them.
- An adapter must define its exact unlocking-script serialization, signature-hash rules, authorization checks, successor-state rules, and validation fixtures. Generic wallet code must not infer these rules from script contents.
- Missing, ambiguous, malformed, or mismatched covenant witness data is rejected before approval or broadcast.

## Transaction safety rules

- Duplicate outpoints, duplicate input indexes, unsupported sighash types, malformed scripts, mismatched sender, invalid UTXO metadata, insufficient wallet fee floor and excessive transaction mass are rejected.
- Existing unselected input signature scripts and transaction metadata are preserved.
- The wallet signs only the explicitly selected inputs it can prove it controls.
- P2SH commitment validation is performed per input. Protocol adapters must additionally validate their covenant-specific witness semantics; a matching P2SH hash alone does not prove that a covenant spend is authorized.
- Submission separately confirms the transaction. The receiving node remains the final consensus/mempool gate; node acceptance does not replace local protocol validation.

## Protocol compatibility

This shared interface is intended to support multiple covenant protocols without pretending their witness formats are interchangeable.

KCC-20 is one protocol adapter, not a generic implementation for all covenants. Other covenant families require independently reviewed adapters and conformance fixtures before the wallet can construct or sign their witnesses. Protocols that supply a complete valid unlocking script can use the pass-through path while the wallet signs separate P2PK funding inputs.

Kasplex and Igra EVM dApps require a separate EVM account derivation/signing implementation and EIP-1193 provider. This wallet does not expose `window.ethereum` or claim EVM signing compatibility.

## Validation status

The shared signing policy and current implementation require Android build, unit tests, device testing, testnet submission, and protocol-specific end-to-end tests. Do not claim universal covenant signing compatibility until each supported adapter passes its own conformance suite and multi-input transaction tests.
