# Vendored hexplay

- **Upstream:** [tmoers/hexplay](https://github.com/tmoers/hexplay), release **0.3.0** (the crate version recorded in `Cargo.toml`).
- **Why vendored:** the workspace applies a local `[patch.crates-io]` override so the application can retain the existing hexplay API while carrying the small compatibility/security patch here.
- **atty removal:** upstream hexplay 0.3.0 used the unmaintained `atty` crate to detect whether standard output is a terminal. This vendored copy uses the standard-library `std::io::IsTerminal` API instead (`std::io::stdout().is_terminal()`), which is available at the crate's declared Rust 1.70 minimum. This removes the obsolete transitive dependency without changing hexplay's public API or terminal-detection intent.
- **Maintenance:** keep the local patch and its regression tests when updating the vendored source. Re-check the upstream release and re-apply/review the `IsTerminal` change rather than restoring `atty`.
