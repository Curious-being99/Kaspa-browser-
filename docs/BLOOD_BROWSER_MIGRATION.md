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

## Pinned BloodView API and Android artifact verification

The Android UI integration is pinned to the Blood language/toolchain repository
`anomalyco/blood`, commit
`287764dca0fb63be83deeb61bfc2c147a5060112` (Blood v0.0.27). This is not
the separate `context-dot-dev/blood-browser` headless automation project.

At that exact upstream commit:

- The official Java class is
  `pkg/ui/android/java/org/bloodlang/ui/BloodView.java`.
- Its class is public and it exposes public constructors
  `BloodView(Context)`, `BloodView(Context, Blending)`, and
  `BloodView(Context, Blending, SurfaceMode)`.
- The class is a `FrameLayout` containing a `SurfaceView` and the official
  `BloodEditor`; its native methods are registered by the upstream Android
  JNI host through `blood_android_register_view`.
- The Android target is `aarch64-unknown-linux-android28`, built as a
  `cdylib` for arm64-v8a with Android NDK API 28 or newer. This target does
  not establish support for armeabi-v7a or x86_64.
- The project build script's intended output filename is
  `libkazium_blood_browser.so`. The expected Kotlin lookup location is
  `ApplicationInfo.nativeLibraryDir/libkazium_blood_browser.so`.

The Kotlin host's reflective class name and Context constructor match the
pinned upstream Java API. However, this is API/source verification only; it
does not prove that the native library builds, loads, renders, or starts on a
device.

### Artifact packaging blocker

Before wiring the host into the browser screen, Gradle must build the pinned
Blood package after staging its upstream sources and package the resulting
`libkazium_blood_browser.so` into the APK's `arm64-v8a` native-library
directory. The current app Gradle configuration replaces the JNI source
directory with the generated Rust signer directory; the Blood build script is
not yet connected to that packaging pipeline. Therefore the Kotlin
`nativeLibraryDir` availability check currently cannot be treated as proof
that the Blood artifact is present in the APK.

Add a dedicated, explicit `buildBloodAndroid` task and make the APK packaging
task depend on it only after the pinned Blood build passes. Keep the output in
the generated JNI directory; do not add checked-in native binaries and do not
alter the Rust signer build or ABI outputs.

### Navigation bridge contract

The existing browser ViewModel already owns URL and search-query interpretation
through `DecentralViewModel.onUserSubmitUrl(rawUrl)`. The Blood host must pass
the user's raw, trimmed address-bar text to that method rather than pre-
normalizing it to an HTTP(S) URL. This preserves the browser's existing search
engine, special command, desktop-mode conversion, tab routing, and URL policy.

The final host callback should be supplied by the existing screen as
`{ rawInput -> viewModel.onUserSubmitUrl(rawInput) }`. Do not add a second
WebView, navigate directly from Blood, or change the existing WebView,
desktop/mobile mode, User-Agent, viewport, Cloudflare/CAPTCHA, cookie, or
storage code.

Do not mount the Blood host or claim runtime verification until the native
artifact is packaged and the exact APK is tested on an Android 9 (API 28) or
newer device/emulator. Device verification must include successful native
library loading, BloodView construction/rendering, address submission through
the existing ViewModel path, and a regression check of the existing browser
navigation and desktop-mode behaviour.

## Blood-owned browser chrome and Android command bridge

The Blood package owns the browser chrome: the address field, Go action, Back,
Forward, Reload, and New Tab controls are declared in
`blood/android_app/main.blood`. Kotlin `BloodBrowserHostView` is a host
adapter only; it must not recreate the address field.

The JNI command bridge in `blood/android_app/browser_host_bridge.c` forwards
Blood commands to `BloodBrowserHostView.onBloodCommand(command, payload)`:

| Command | Meaning |
|---:|---|
| 1 | Navigate using raw address-bar text |
| 2 | Back |
| 3 | Forward |
| 4 | Reload |
| 5 | New tab |

The JNI callback posts to Android's main thread. The screen integration must map
command 1 directly to `viewModel.onUserSubmitUrl(rawInput)`. Do not normalize
or rewrite the input in Blood or in the adapter. Commands 2–5 must map to the
existing browser host operations rather than creating parallel tab or history
state in Kotlin.

This remains a migration scaffold until the pinned Blood package and JNI bridge
compile and pass runtime tests. Android System WebView remains the page renderer
and retains its existing desktop/mobile mode, User-Agent, viewport,
Cloudflare/CAPTCHA, cookie/storage, permissions, and lifecycle behaviour.
The wallet, signer, key handling, seed phrase handling, transaction
construction, and all wallet-related Kotlin/Rust code are explicitly out of
scope and must not be edited.

Do not mount Blood over the page viewport. The eventual screen integration must
be feature-gated and render Blood chrome only in its reserved toolbar region,
falling back to the existing Kotlin toolbar if native loading fails. Completion
requires Blood compiler and Android Gradle builds, APK native-library
inspection, and Android 9+ runtime tests on an ABI-compatible device/emulator.
