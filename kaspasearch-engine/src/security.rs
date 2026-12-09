//! Client-side heuristic URL inspection guard for Kaspa Browser.
//!
//! Performs offline lexical checks for known cryptojacking domains, common brand typosquats,
//! confusable Unicode homograph spoofing, and high-entropy domain labels. This module is a
//! best-effort heuristic warning helper, not a replacement for TLS verification or network firewalls.

use crate::privacy::PrivacyGuard;
use serde::{Deserialize, Serialize};

/// Detailed heuristic verdict for a given URL or domain.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SecurityVerdict {
    pub is_safe: bool,
    pub threat_type: Option<String>,
    pub risk_score: u8,
    pub matched_target: Option<String>,
    pub reason: String,
}

impl SecurityVerdict {
    pub fn safe(reason: &str) -> Self {
        Self {
            is_safe: true,
            threat_type: None,
            risk_score: 0,
            matched_target: None,
            reason: reason.to_string(),
        }
    }

    pub fn threat(threat_type: &str, risk_score: u8, target: Option<&str>, reason: &str) -> Self {
        Self {
            is_safe: false,
            threat_type: Some(threat_type.to_string()),
            risk_score,
            matched_target: target.map(|s| s.to_string()),
            reason: reason.to_string(),
        }
    }
}

/// Protected brand domains frequently targeted by homograph and typosquatting attacks.
const PROTECTED_BRANDS: &[&str] = &[
    "google.com",
    "accounts.google.com",
    "youtube.com",
    "kaspa.org",
    "apple.com",
    "amazon.com",
    "microsoft.com",
    "paypal.com",
    "binance.com",
    "coinbase.com",
    "github.com",
    "wikipedia.org",
    "cloudflare.com",
];

/// Known browser-based cryptojacking and coin-mining domains.
const CRYPTOJACKING_DOMAINS: &[&str] = &[
    "coinhive.com",
    "coin-hive.com",
    "crypto-loot.com",
    "cryptoloot.pro",
    "jsecoin.com",
    "webminepool.com",
    "minr.pw",
    "monerominer.rocks",
    "cloudcoins.co",
    "miner.pr0gramm.com",
    "coin-have.com",
];

/// Known typosquats and fake login phishing domains.
const COMMON_TYPOSQUAT_PATTERNS: &[(&str, &str)] = &[
    ("goolge.com", "google.com"),
    ("gooogle.com", "google.com"),
    ("goggle.com", "google.com"),
    ("accounts-google.com", "accounts.google.com"),
    ("google-security-login.com", "accounts.google.com"),
    ("youutube.com", "youtube.com"),
    ("youtubee.com", "youtube.com"),
    ("kasspa.org", "kaspa.org"),
    ("kasppa.org", "kaspa.org"),
    ("binance-verify.com", "binance.com"),
    ("coinbase-support.com", "coinbase.com"),
    ("paypal-security.com", "paypal.com"),
    ("metamask-login.com", "metamask.io"),
];

pub struct SecurityGuard;

impl SecurityGuard {
    /// Evaluates a URL against cryptojacking blocklists, typosquat patterns,
    /// Unicode confusable homographs, and high-entropy domain labels.
    pub fn inspect_url(url: &str) -> SecurityVerdict {
        let trimmed = url.trim();
        if trimmed.is_empty() {
            return SecurityVerdict::safe("Empty URL");
        }

        let lower = trimmed.to_ascii_lowercase();

        if lower.starts_with("data:")
            || lower.starts_with("blob:")
            || lower.starts_with("about:")
            || lower.starts_with("kaspa:")
            || lower.starts_with("dnet:")
            || lower.starts_with("ipfs:")
            || lower.starts_with("hyper:")
        {
            return SecurityVerdict::safe("Browser or URI scheme exempt from host inspection");
        }

        let host = match Self::extract_host(trimmed) {
            Some(h) => h,
            None => return SecurityVerdict::safe("No host extracted"),
        };
        let raw_unicode_host = Self::extract_raw_unicode_host(trimmed).unwrap_or_else(|| host.clone());

        if PrivacyGuard::is_loopback_or_private_host(&host) {
            return SecurityVerdict::safe("Local or private network endpoint");
        }

        if Self::is_exempt_infrastructure(&host) {
            return SecurityVerdict::safe("Essential infrastructure or verified domain");
        }

        for &bad in CRYPTOJACKING_DOMAINS {
            if Self::host_matches_domain(&host, bad) {
                return SecurityVerdict::threat(
                    "MALICIOUS_CRYPTOJACKING",
                    95,
                    Some(bad),
                    "Known browser cryptojacking or unauthorized background miner",
                );
            }
        }

        for &(typo, target) in COMMON_TYPOSQUAT_PATTERNS {
            if Self::host_matches_domain(&host, typo) {
                return SecurityVerdict::threat(
                    "TYPOSQUATTING",
                    90,
                    Some(target),
                    &format!("Typosquatting deceptive domain mimicking {}", target),
                );
            }
        }

        if let Some(verdict) = Self::detect_homograph_attack(&raw_unicode_host) {
            return verdict;
        }
        if raw_unicode_host != host {
            if let Some(verdict) = Self::detect_homograph_attack(&host) {
                return verdict;
            }
        }

        if let Some(verdict) = Self::detect_dga_entropy(&host) {
            return verdict;
        }

        SecurityVerdict::safe("No malicious indicators found")
    }

    pub fn extract_host(url: &str) -> Option<String> {
        PrivacyGuard::extract_host_fast(url)
    }

    fn extract_raw_unicode_host(url: &str) -> Option<String> {
        let trimmed = url.trim();
        let after_scheme = match trimmed.find("://") {
            Some(idx) => &trimmed[idx + 3..],
            None => trimmed,
        };
        if after_scheme.is_empty() {
            return None;
        }
        let authority_end = after_scheme
            .find(|c| c == '/' || c == '?' || c == '#')
            .unwrap_or(after_scheme.len());
        let authority = &after_scheme[..authority_end];
        let host_port = match authority.rfind('@') {
            Some(at) => &authority[at + 1..],
            None => authority,
        };
        let host = if let Some(stripped) = host_port.strip_prefix('[') {
            match stripped.find(']') {
                Some(close) => &stripped[..close],
                None => return None,
            }
        } else {
            match host_port.find(':') {
                Some(colon) => &host_port[..colon],
                None => host_port,
            }
        };
        let clean = host.trim().trim_end_matches('.');
        if clean.is_empty() {
            None
        } else {
            Some(clean.to_lowercase())
        }
    }

    fn host_matches_domain(host: &str, domain: &str) -> bool {
        host == domain || host.ends_with(&format!(".{}", domain))
    }

    fn detect_homograph_attack(host: &str) -> Option<SecurityVerdict> {
        let is_punycode = host.contains("xn--");

        let mut skeleton = String::with_capacity(host.len());
        let mut contains_confusables = false;

        for c in host.chars() {
            let mapped = match c {
                // Cyrillic Lookalikes
                '\u{0430}' => { contains_confusables = true; 'a' }
                '\u{0441}' => { contains_confusables = true; 'c' }
                '\u{0435}' => { contains_confusables = true; 'e' }
                '\u{0456}' => { contains_confusables = true; 'i' }
                '\u{0458}' => { contains_confusables = true; 'j' }
                '\u{043E}' => { contains_confusables = true; 'o' }
                '\u{0440}' => { contains_confusables = true; 'p' }
                '\u{0455}' => { contains_confusables = true; 's' }
                '\u{0443}' => { contains_confusables = true; 'y' }
                '\u{0445}' => { contains_confusables = true; 'x' }
                // Greek Lookalikes
                '\u{03BF}' => { contains_confusables = true; 'o' }
                '\u{03BD}' => { contains_confusables = true; 'v' }
                '\u{03C1}' => { contains_confusables = true; 'p' }
                other => other,
            };
            skeleton.push(mapped);
        }

        let skeleton_lower = skeleton.to_lowercase();

        for &brand in PROTECTED_BRANDS {
            if (contains_confusables || is_punycode)
                && Self::host_matches_domain(&skeleton_lower, brand)
            {
                return Some(SecurityVerdict::threat(
                    "PHISHING_HOMOGRAPH",
                    98,
                    Some(brand),
                    &format!("Homograph visual spoofing attack targeting {}", brand),
                ));
            }
        }

        None
    }

    fn detect_dga_entropy(host: &str) -> Option<SecurityVerdict> {
        let main_label = host.split('.').next().unwrap_or(host);
        if main_label.len() < 12 {
            return None;
        }

        let mut counts = [0u32; 256];
        let bytes = main_label.as_bytes();
        for &b in bytes {
            counts[b as usize] += 1;
        }

        let len_f = bytes.len() as f64;
        let mut entropy = 0.0f64;
        for &count in &counts {
            if count > 0 {
                let p = count as f64 / len_f;
                entropy -= p * p.log2();
            }
        }

        let vowel_count = bytes
            .iter()
            .filter(|&&b| matches!(b, b'a' | b'e' | b'i' | b'o' | b'u'))
            .count();
        let vowel_ratio = vowel_count as f64 / len_f;

        if entropy > 3.85 && vowel_ratio < 0.15 {
            return Some(SecurityVerdict::threat(
                "SUSPICIOUS_DGA",
                75,
                None,
                "High entropy domain structure consistent with algorithmically generated malware domain (DGA)",
            ));
        }

        None
    }

    fn is_exempt_infrastructure(host: &str) -> bool {
        let h = host.to_ascii_lowercase();
        if h == "accounts.google.com"
            || h == "myaccount.google.com"
            || h == "google.com"
            || h.ends_with(".google.com")
            || h == "youtube.com"
            || h == "m.youtube.com"
            || h.ends_with(".youtube.com")
            || h == "googlevideo.com"
            || h.ends_with(".googlevideo.com")
            || h.ends_with(".ytimg.com")
            || h.ends_with(".googleapis.com")
            || h.ends_with(".gstatic.com")
            || h.ends_with(".googleusercontent.com")
        {
            return true;
        }

        if Self::host_matches_domain(&h, "kaspa.org")
            || Self::host_matches_domain(&h, "kas.pa")
            || Self::host_matches_domain(&h, "kaspa.stream")
        {
            return true;
        }

        if Self::host_matches_domain(&h, "wikipedia.org")
            || Self::host_matches_domain(&h, "cloudflare.com")
            || Self::host_matches_domain(&h, "github.com")
            || Self::host_matches_domain(&h, "w3.org")
        {
            return true;
        }

        false
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_exempt_infrastructure() {
        let v1 = SecurityGuard::inspect_url("https://accounts.google.com/signin/v2");
        assert!(v1.is_safe);

        let v2 = SecurityGuard::inspect_url("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        assert!(v2.is_safe);

        let v3 = SecurityGuard::inspect_url("https://kaspa.org");
        assert!(v3.is_safe);
    }

    #[test]
    fn test_cryptojacking_and_bypass_resilience() {
        let v = SecurityGuard::inspect_url("https://coinhive.com/lib/coinhive.min.js");
        assert!(!v.is_safe);
        assert_eq!(v.threat_type, Some("MALICIOUS_CRYPTOJACKING".to_string()));

        // Query string containing localhost must NOT exempt a malicious host
        let bypass_query = SecurityGuard::inspect_url("https://coinhive.com/lib?redirect=http://localhost:8080");
        assert!(!bypass_query.is_safe);

        // Userinfo containing trusted brand must NOT fool host extractor
        let bypass_userinfo = SecurityGuard::inspect_url("https://kaspa.org@goolge.com/login");
        assert!(!bypass_userinfo.is_safe);
        assert_eq!(bypass_userinfo.threat_type, Some("TYPOSQUATTING".to_string()));
    }

    #[test]
    fn test_homograph_attack_detection() {
        let malicious_homograph = format!("https://g\u{043E}\u{043E}gle.com/login");
        let v = SecurityGuard::inspect_url(&malicious_homograph);
        assert!(!v.is_safe);
        assert_eq!(v.threat_type, Some("PHISHING_HOMOGRAPH".to_string()));
        assert_eq!(v.matched_target, Some("google.com".to_string()));
    }

    #[test]
    fn test_typosquatting_detection() {
        let v = SecurityGuard::inspect_url("https://goolge.com/search");
        assert!(!v.is_safe);
        assert_eq!(v.threat_type, Some("TYPOSQUATTING".to_string()));
        assert_eq!(v.matched_target, Some("google.com".to_string()));
    }
}
