# Covenant spend adapter requirements

## Security boundary

Covenant witnesses are protocol-specific. The wallet MUST NOT infer an unlocking
script from a covenant label, a token symbol, an indexer response, a public-key
substring, or another input's redeem script.

Every P2SH input is handled independently:

1. Require the dApp to provide that input's redeem script (or retrieve it from an
   authenticated local record keyed by the exact outpoint).
2. Verify BLAKE2b-256(redeem_script) against that input's P2SH locking script.
3. Identify exactly one registered adapter using authenticated deployment/template
   data.
4. Validate the complete protocol state, input relationships, continuation outputs,
   authorization, and witness arguments.
5. Ask the adapter to construct the exact consensus unlocking script.
6. Verify the completed transaction against protocol conformance vectors before
   permitting broadcast.

No adapter means no covenant signing. There is no generic P2SH witness fallback.

## Adapter admission checklist

A protocol adapter may be registered only after all of the following are present:

- A pinned, reviewable protocol specification and deployment provenance.
- Exact state and witness serialization, including byte order and push encoding.
- Authentication of program/template identity and the P2SH commitment.
- Authorization rules for every owner, delegation, borrowing, and co-spend mode.
- Multi-input and multi-output rules, including leader/delegator roles.
- Continuation, change, fee, mass, and storage-mass validation.
- Independent per-input redeem-script handling.
- Positive and negative consensus conformance fixtures.
- Tests for malformed state, missing witnesses, wrong keys, wrong co-spends,
  replay/mismatched outpoints, and altered outputs.
- Native signer integration and pre-submit UTXO revalidation.
- Successful CI on supported Android ABIs and Rust targets.

Fixture identifiers and specification revisions are mandatory adapter metadata.
An adapter without fixtures is rejected at registry construction.

## Current implementation status

| Protocol/path | Status |
|---|---|
| Ordinary P2PK | Existing wallet signing path; preserve unchanged |
| P2SH-P2PK deposit | Existing restricted path; per-input redeem-script authentication |
| KCC-20 owner scheme 0x00 / borrow scheme 0x00 | Existing restricted implementation; requires CI and consensus-fixture verification |
| KCC-20 owner schemes 0x01–0x03 | Disabled pending verified authorization/witness fixtures |
| KCC-20 owner scheme 0x04 | Do not enable solely from covenant-ID presence; requires protocol-level authorization fixture |
| KCC-20 borrow schemes 0x01–0x03 | Disabled; no witness is synthesized |
| KCC-20 non-zero extension commitments | Disabled until an extension-specific adapter is verified |
| Other covenant families | Unsupported until their own adapter and fixtures are implemented |

## Important

The registry is an extension boundary, not a claim that all Kaspa covenant
protocols are implemented. Do not register a placeholder adapter or return a
fabricated witness to make a protocol appear supported. Universal support is
achieved only when each protocol has its own verified adapter and fixtures.
