# Kaspa Post-Quantum Engine

An isolated Rust cryptography crate under `kaspawallet-signer`. The first
implementation provides:

- FIPS 205 SLH-DSA-SHAKE-256f signatures (fast Category 5 parameter set).
- OS-CSPRNG-backed key generation and hedged signing.
- Fixed application context for wallet protocol separation.
- SHAKE256 and SHA-512 domain-separated digests with length-prefixed framing.
- Positive, tampering, malformed-input, and framing tests.

## Important integration boundary

This crate does **not** replace Rusty-Kaspa's consensus transaction-signing
algorithm, alter existing Kaspa address derivation, or change the wallet's
prepare -> review -> approve -> broadcast sequence. It is an additive
cryptographic engine for a separately versioned post-quantum authorization
path. Existing wallet behavior remains unchanged until a separately reviewed
protocol and on-chain compatibility design authorizes integration.

FORS and WOTS+ are already components of FIPS 205 SLH-DSA. They are not
reimplemented here.

## Security status

FIPS 205 is a NIST standard. This crate depends on the Rust `fips205` 0.5.0
implementation. The dependency's published documentation describes its
constant-time design and test-vector coverage; this project has not performed
an independent cryptographic audit of that implementation. Passing these
tests is not a certification or proof of long-term security.

No algorithm can be promised unbreakable for 1,000 years. Keep algorithm IDs
and key envelopes versioned, retain verification support for historical
signatures, and plan controlled migration when standards or cryptanalysis
change.

## Build and test

From the repository root:

```sh
cargo fmt --manifest-path kaspawallet-signer/post-quantum-engine/Cargo.toml -- --check
cargo test --manifest-path kaspawallet-signer/post-quantum-engine/Cargo.toml
cargo clippy --manifest-path kaspawallet-signer/post-quantum-engine/Cargo.toml --all-targets -- -D warnings
```
