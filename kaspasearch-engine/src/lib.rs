//! Local Rust helper library for Kaspa Browser (Android JNI & desktop core).
//!
//! Boundary clarification:
//! - Provides client-side tracker/ad URL filtering, HTML Reader Mode sanitization, heuristic
//!   phishing/homograph URL inspection, AEAD/X25519 transport crypto helpers, and experimental
//!   KRP/1 double-hop relay packet framing.
//! - This crate is NOT a Kaspa L1 blockchain node, consensus engine, web search engine,
//!   web crawler/index, or production Tor-grade mixnet.

use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jbyteArray, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

pub mod api;
pub mod crypto;
pub mod privacy;
pub mod reader;
pub mod relay;
pub mod relay_server;
pub mod security;
pub use kaspawallet_signer as wallet_signer;

use std::sync::OnceLock;

static RELAY_CORE: OnceLock<relay::NativePrivacyRelayCore> = OnceLock::new();

fn to_jstring(env: &mut JNIEnv, value: &str) -> jstring {
    match env.new_string(value) {
        Ok(s) => s.into_raw(),
        Err(_) => env
            .new_string("")
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut()),
    }
}

fn get_relay_core() -> &'static relay::NativePrivacyRelayCore {
    RELAY_CORE.get_or_init(relay::NativePrivacyRelayCore::new)
}

// ============================================================================
// KaspaPrivacyEngine JNI Exports
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaPrivacyEngine_nativeSanitizeUrl(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jstring {
    let raw_str: String = match env.get_string(&input) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, ""),
    };

    let clean_str = api::sanitize_url(&raw_str);
    to_jstring(&mut env, &clean_str)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaPrivacyEngine_nativeIsTrackerOrAd(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
) -> jboolean {
    let raw_url: String = match env.get_string(&url) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };

    if api::is_tracker_or_ad(&raw_url) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaPrivacyEngine_nativeExtractHostFast(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
) -> jstring {
    let raw_url: String = match env.get_string(&url) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };

    match api::extract_host(&raw_url) {
        Some(host) => env.new_string(host).map(|js| js.into_raw()).unwrap_or(std::ptr::null_mut()),
        None => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaPrivacyEngine_nativeIsGoogleAccountDomain(
    mut env: JNIEnv,
    _class: JClass,
    host: JString,
) -> jboolean {
    let raw_host: String = match env.get_string(&host) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };

    if api::is_google_account_domain(&raw_host) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaPrivacyEngine_nativeIsGoogleAccountOrAuthUrl(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
) -> jboolean {
    let raw_url: String = match env.get_string(&url) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };

    if api::is_google_account_or_auth_url(&raw_url) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

// ============================================================================
// UBlockEngine JNI Exports
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_com_example_network_UBlockEngine_nativeShouldBlock(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
) -> jboolean {
    let raw_url: String = match env.get_string(&url) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };

    if api::should_block(&raw_url) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

// ============================================================================
// CryptoUtils JNI Exports
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeSha256(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jstring {
    let raw_str: String = match env.get_string(&input) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, ""),
    };

    let hash_hex = crypto::sha256(&raw_str);
    to_jstring(&mut env, &hash_hex)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeSha256Raw(
    env: JNIEnv,
    _class: JClass,
    input: JByteArray,
) -> jbyteArray {
    let raw_bytes: Vec<u8> = match env.convert_byte_array(&input) {
        Ok(b) => b,
        Err(_) => return std::ptr::null_mut(),
    };

    let hash = crypto::sha256_raw(&raw_bytes);
    match env.byte_array_from_slice(&hash) {
        Ok(arr) => arr.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeSha256Bytes(
    mut env: JNIEnv,
    _class: JClass,
    input: JByteArray,
) -> jstring {
    let raw_bytes: Vec<u8> = match env.convert_byte_array(&input) {
        Ok(b) => b,
        Err(_) => return to_jstring(&mut env, ""),
    };

    let hash_hex = crypto::sha256_bytes(&raw_bytes);
    to_jstring(&mut env, &hash_hex)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeHexToBytes(
    mut env: JNIEnv,
    _class: JClass,
    hex: JString,
) -> jbyteArray {
    let raw_hex: String = match env.get_string(&hex) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };

    let bytes = crypto::hex_to_bytes(&raw_hex);
    match env.byte_array_from_slice(&bytes) {
        Ok(arr) => arr.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_CryptoUtils_nativeGenerateCid(
    mut env: JNIEnv,
    _class: JClass,
    content: JString,
) -> jstring {
    let raw_content: String = match env.get_string(&content) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, ""),
    };

    let cid = crypto::generate_cid(&raw_content);
    to_jstring(&mut env, &cid)
}

// ============================================================================
// KaspaReaderMode Native JNI Exports
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaReaderMode_nativeExtractArticle(
    mut env: JNIEnv,
    _class: JClass,
    raw_html: JString,
    url: JString,
) -> jstring {
    let html_str: String = match env.get_string(&raw_html) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, "{}"),
    };

    let url_str: Option<String> = env.get_string(&url).ok().map(|s| s.into());

    let article = reader::NativeReaderEngine::extract_article(&html_str, url_str.as_deref());
    let json = serde_json::to_string(&article).unwrap_or_else(|_| "{}".to_string());
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaReaderMode_nativeGenerateReaderHtml(
    mut env: JNIEnv,
    _class: JClass,
    raw_html: JString,
    theme: JString,
    font_size: jni::sys::jint,
) -> jstring {
    let html_str: String = match env.get_string(&raw_html) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, ""),
    };

    let theme_str: String = env
        .get_string(&theme)
        .map(|s| s.into())
        .unwrap_or_else(|_| "dark".to_string());

    let article = reader::NativeReaderEngine::extract_article(&html_str, None);
    let full_html =
        reader::NativeReaderEngine::generate_reader_html(&article, &theme_str, font_size);
    to_jstring(&mut env, &full_html)
}

// ============================================================================
// KaspaSecurityGuard Native JNI Exports
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaSecurityGuard_nativeInspectUrl(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
) -> jstring {
    let raw_url: String = match env.get_string(&url) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, "{}"),
    };

    let verdict = security::SecurityGuard::inspect_url(&raw_url);
    let json = serde_json::to_string(&verdict).unwrap_or_else(|_| "{}".to_string());
    to_jstring(&mut env, &json)
}

// ============================================================================
// KaspaPrivacyRelayEngine (Experimental KRP/1 Dual-Hop Packet Framing) JNI Exports
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaPrivacyRelayEngine_nativeGetDirectoryRelays(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let relays = relay::NativePrivacyRelayCore::get_directory_relays();
    let json = serde_json::to_string(&relays).unwrap_or_else(|_| "[]".to_string());
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaPrivacyRelayEngine_nativeCreateCircuit(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let core = get_relay_core();
    let circuit = core.create_circuit();
    let json = serde_json::to_string(&circuit).unwrap_or_else(|_| "{}".to_string());
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaPrivacyRelayEngine_nativeGetActiveCircuit(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let core = get_relay_core();
    let circuit = core.get_or_create_active_circuit();
    let json = serde_json::to_string(&circuit).unwrap_or_else(|_| "{}".to_string());
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaPrivacyRelayEngine_nativeBuildRelayEnvelope(
    mut env: JNIEnv,
    _class: JClass,
    destination_url: JString,
    method: JString,
    headers_json: JString,
) -> jstring {
    let raw_url: String = match env.get_string(&destination_url) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, "{}"),
    };
    let raw_method: String = match env.get_string(&method) {
        Ok(s) => s.into(),
        Err(_) => "GET".to_string(),
    };
    let raw_headers: String = match env.get_string(&headers_json) {
        Ok(s) => s.into(),
        Err(_) => "{}".to_string(),
    };

    let core = get_relay_core();
    match core.build_relay_envelope(&raw_url, &raw_method, &raw_headers, None) {
        Ok(envelope) => to_jstring(&mut env, &envelope),
        Err(e) => {
            let err_json = serde_json::json!({ "error": e }).to_string();
            to_jstring(&mut env, &err_json)
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaPrivacyRelayEngine_nativeRecordBytes(
    _env: JNIEnv,
    _class: JClass,
    bytes_count: jni::sys::jlong,
) {
    if bytes_count > 0 {
        let core = get_relay_core();
        core.record_relayed_bytes(bytes_count as u64);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_network_KaspaPrivacyRelayEngine_nativeSendCellOverTunnel(
    mut env: JNIEnv,
    _class: JClass,
    destination_url: JString,
    method: JString,
    headers_json: JString,
) -> jstring {
    let raw_url: String = match env.get_string(&destination_url) {
        Ok(s) => s.into(),
        Err(_) => return to_jstring(&mut env, "{}"),
    };
    let raw_method: String = match env.get_string(&method) {
        Ok(s) => s.into(),
        Err(_) => "GET".to_string(),
    };
    let raw_headers: String = match env.get_string(&headers_json) {
        Ok(s) => s.into(),
        Err(_) => "{}".to_string(),
    };

    let core = get_relay_core();
    match core.execute_cell_over_tunnel(&raw_url, &raw_method, &raw_headers, None) {
        Ok(json_res) => to_jstring(&mut env, &json_res),
        Err(e) => {
            let err_json = serde_json::json!({
                "statusCode": 502,
                "statusMessage": format!("KRP Tunnel Native Error: {}", e),
                "headers": {},
                "bodyHex": "",
                "exitNodeName": "Kaspa KRP Shield"
            })
            .to_string();
            to_jstring(&mut env, &err_json)
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_engine_KazviewNativeCore_rustEvalSpeculativePreload(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
    privacy_relay_or_incognito: jboolean,
    low_ram_device: jboolean,
) -> jni::sys::jint {
    let raw_url: String = match env.get_string(&url) {
        Ok(s) => s.into(),
        Err(_) => return kaspasearch_core::api::SpeculativePreloadDecision::SkipInvalidUrl as i32,
    };
    kaspasearch_core::api::evaluate_speculative_preload(
        &raw_url,
        privacy_relay_or_incognito == JNI_TRUE,
        low_ram_device == JNI_TRUE,
    ) as i32
}
