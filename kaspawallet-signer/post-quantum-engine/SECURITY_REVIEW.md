# Security Review and Live-Wallet Gates

## Status
This is an isolated cryptographic engine, not approved for live-fund transaction authorization. FIPS 205 is standardized; the selected Rust implementation and this wrapper have not been independently audited.

## Required before live wallet use
1. Pin and verify upstream source and crate checksum.
2. Run upstream FIPS 205 ACVP/NIST and SLotH known-answer tests, plus wrapper negative tests.
3. Build Android aarch64-linux-android and armv7-linux-androideabi with the project's supported NDK.
4. Benchmark key generation, signing and verification on representative ARM64 and ARMv7 devices.
5. Implement Android KeyProtector with non-exportable Android Keystore AES-GCM keys, unique 96-bit nonces, authenticated metadata, backup/recovery and rotation tests. Detect StrongBox support; do not silently weaken an enforced hardware policy.
6. Independently audit dependency, wrapper, RNG, serialization, nonce lifecycle, JNI, storage adapter, error handling and transaction policy.
7. Define key enrollment, policy governance, rotation, revocation, recovery, replay protection and version migration.
8. Run a wallet-level test matrix before enabling an opt-in policy.

## Hybrid authorization model
- Rusty-Kaspa remains authoritative for transaction construction, consensus signatures, validation, txid calculation and broadcast.
- The PQ proof signs network ID, policy ID, canonical consensus txid and enrolled PQ key fingerprint.
- A wallet verifier must require BOTH the ordinary Kaspa consensus signature and the detached PQ authorization proof when policy says hybrid authorization is enabled.
- Current Kaspa consensus nodes do not validate this detached proof. It is an application-layer authorization gate, not a new consensus signature. Do not append it to transaction script data or claim network-wide enforcement.
- A missing or invalid PQ proof must fail closed before the existing submit path when a local hybrid policy is enabled.

## Key persistence
Rust exposes a KeyProtector trait; no raw wrapping key or password is stored. Android must implement it using non-exportable Keystore AES-GCM and a fresh unique nonce for every encryption under a key. The test-only protector uses a fixed nonce only in tests and must never ship as production code. The FIPS 205 private-key encoding is 128 bytes; upstream restore recomputes and checks the public root. Decrypted bytes must remain in zeroizing buffers and never cross JNI or enter logs.

## Limitations
CI and benchmarks are not security certification. No design can guarantee 1,000-year unbreakability.
