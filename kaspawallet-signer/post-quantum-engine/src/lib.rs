//! Isolated post-quantum hash-based cryptography for the Kaspa wallet.
//!
//! This crate deliberately does not replace Kaspa consensus transaction
//! signing. It exposes a separate FIPS 205 SLH-DSA key/signature API for
//! protocol migration and hybrid-signature work.

#![forbid(unsafe_code)]

pub mod hash;
pub mod hybrid;
pub mod key_storage;
pub mod slh_dsa;
pub mod threat_feed;
pub mod threat_policy;

pub use slh_dsa::{SigningKey, VerifyingKey};

/// Stable algorithm identifier for serialized key and signature envelopes.
pub const ALGORITHM_ID: &str = "SLH-DSA-SHAKE-256f";
/// Version of this engine's application-level domain separation.
pub const ENGINE_VERSION: u16 = 1;
