# Blood Browser Core Migration

## Goal

Introduce Blood incrementally into Kazium Browser while retaining Android System WebView as the page-rendering engine and preserving the existing Kotlin implementation as a fallback.

## Current architecture

- Android application: Kotlin, Jetpack Compose, MVVM.
- Browser rendering and platform integration: Kazview over Android System WebView and Jetpack WebKit.
- Main browser workspace: `app/src/main/java/com/example/ui/BrowserGatewayScreen.kt`.
- App navigation shell: `app/src/main/java/com/example/ui/MainScreen.kt`.

## Non-negotiable compatibility boundaries

The first migration stage must not modify or replace:
- Desktop/mobile mode toggle behaviour.
- Desktop viewport document-start scripts or User-Agent handling.
- Cloudflare and other CAPTCHA/challenge compatibility behaviour.
- WebView creation/configuration, cookie handling, storage, SSL handling, downloads, permissions, file chooser, or lifecycle integration.
- Wallet, dApp signing, credential vault, autofill, or privacy/security boundaries.

These remain owned by the existing Android/Kotlin implementation until separately reviewed and tested.

## Proposed architecture

1. Add a standalone Blood package for platform-independent browser domain logic.
2. Keep Android WebView and all Android framework interactions in Kotlin.
3. Expose a small, versioned C ABI from Blood for browser-state operations only.
4. Add a Kotlin adapter that calls Blood when the native library is available and falls back to the existing Kotlin implementation otherwise.
5. Keep Compose as the Android presentation host initially. Blood can own browser state transitions and produce typed view models; Compose renders those models using Android-native controls. Do not assume Blood's desktop/native UI renderer can be embedded as an Android Activity UI without a proven Android backend.
6. Migrate one isolated feature at a time, with parity tests against the existing behaviour.

## Android compatibility

Blood's documented Android target currently requires Android API 28 or newer. The app supports API 24+, so the Blood backend must be optional and runtime-gated. API 24-27 must continue using the Kotlin implementation. Build and test the exact Android ABIs and minimum runtime requirements before enabling the Blood backend by default.

## First milestone

Implement and test a pure browser-state module with no WebView, Android, wallet, cryptography, networking, or filesystem responsibilities. Initial state operations:
- Create, select, and close tabs.
- Track active tab identity.
- Update a tab's URL and title from trusted host callbacks.
- Back/forward capability flags supplied by the Android WebView host.
- Preserve stable tab ordering and reject invalid tab identifiers.

Do not move navigation execution into Blood in this milestone. Kotlin remains responsible for invoking WebView navigation and receiving WebView callbacks.

## Validation gates

- Blood package passes `blood check`, `blood test`, and `blood lint`.
- C ABI is explicit, versioned, bounded, and does not expose Blood-owned pointers to Kotlin.
- Kotlin adapter handles missing library, unsupported API level, ABI mismatch, and native errors without crashing.
- Existing Android unit tests and browser regression tests remain green.
- Manual regression verifies mobile mode, desktop mode, Cloudflare verification, cookies, tabs, back/forward, reload, downloads, file chooser, and app lifecycle.

## Rollout

Keep the Blood backend disabled by default until parity and device testing pass. Enable it behind an internal feature flag, then expand only after regression evidence. Never delete the Kotlin fallback as part of the initial migration.
