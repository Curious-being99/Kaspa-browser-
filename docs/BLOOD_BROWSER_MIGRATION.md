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
4. Use Blood's `ui.android` package and its documented `BloodView` Android View integration for the new browser UI on API 28+. The existing Activity/Compose shell may host that View through Android's View interop; do not replace the app's Activity or other app screens in this migration.
5. Keep the current Kotlin/Compose browser UI as a rollback path on API 28+ until the Blood screen passes device regression testing. Retain it as the active UI on ABIs for which the pinned Blood release has no supported Android target.
6. Kotlin remains the WebView adapter: it creates/configures WebViews, owns cookies/storage/permissions/lifecycle, invokes navigation, and forwards trusted tab/page events to Blood. Blood must never create or retain Android WebView objects.
7. Migrate one isolated browser surface at a time, with parity tests against existing behaviour.

## Android compatibility

Blood's Android target is `aarch64-unknown-linux-android28` (API 28+) and emits `cdylib`, `dylib`, and `ir`, but not `staticlib`. The official `ui.android` package documents both a native Activity host and an embeddable `BloodView` Android View (with Java helper sources); the embedded View path requires minimum API 28. The app supports API 24+, so the Blood UI must be runtime-gated: API 28+ can use BloodView after ABI/build/device validation, while API 24–27 keep the existing Kotlin/Compose browser UI. Build and test arm64-v8a and every ABI actually shipped before enabling Blood by default.

## First milestone

Implement and test a pure browser-state module with no WebView, Android, wallet, cryptography, networking, or filesystem responsibilities. The initial module accepts host-confirmed tab transitions and tracks active tab identity/count. Kotlin remains authoritative for actual tab ordering, URL/title, navigation history, and WebView lifecycle until the UI bridge is integrated.

Do not move navigation execution into Blood in this milestone. Kotlin remains responsible for invoking WebView navigation and receiving WebView callbacks.

## Blood UI integration milestone

After the state module passes Blood checks:
- Add a Blood browser-screen package using the official `ui.android` `Surface`/scene APIs.
- Add the official `BloodView` Java helper sources and C23 Android host integration exactly as documented by the pinned Blood release; do not hand-roll JNI.
- Host the BloodView inside the existing Activity/Compose interop on API 28+ only.
- Keep unsupported ABIs on the Kotlin browser UI until a Blood Android target for those ABIs is available and verified.
- Connect address bar, toolbar, tabs and menus to typed Blood messages; route navigation requests back to Kotlin's WebView adapter.
- Do not touch the current desktop toggle, viewport scripts, User-Agent, Cloudflare/captcha, cookies or WebView configuration while introducing the new UI.

## Validation gates

- Blood package passes `blood check`, `blood test`, and `blood lint`.
- C ABI is explicit, versioned, bounded, and does not expose Blood-owned pointers to Kotlin.
- Kotlin adapter handles missing library, unsupported API level, ABI mismatch, and native errors without crashing.
- Existing Android unit tests and browser regression tests remain green.
- Manual regression verifies mobile mode, desktop mode, Cloudflare verification, cookies, tabs, back/forward, reload, downloads, file chooser, and app lifecycle.

## Rollout

Keep the Blood backend disabled by default until parity and device testing pass. Enable it behind an internal feature flag, then expand only after regression evidence. Never delete the Kotlin fallback as part of the initial migration.
