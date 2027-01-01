# Context.dev Blood Browser: integration assessment

Upstream project: https://github.com/context-dot-dev/blood-browser

## Decision

Treat Context.dev Blood Browser as a separate, optional **headless automation and web-compatibility test tool**. Do not replace Android System WebView with it, do not package its executable in the Android APK, and do not use it as the implementation of the BloodView UI migration in this PR.

This repository is distinct from the Blood language/toolchain project already used by the Android BloodView experiment:

- `context-dot-dev/blood-browser`: a standalone headless browser and automation server.
- `anomalyco/blood`: the Blood language/toolchain and `ui.android` / BloodView sources used by the Android experiment.

They are related by the Blood language ecosystem, but they are not interchangeable projects or browser engines.

## What the upstream project provides

The upstream README describes a standalone browser aimed at scraping and automation, with:

- HTML, Markdown, links, extraction, JavaScript evaluation, screenshots and PDF commands.
- An HTTP automation server.
- Chrome DevTools Protocol (CDP) compatibility for Playwright and Puppeteer clients.
- WebDriver compatibility for Selenium.
- An MCP server for agent-driven automation.

The upstream README currently documents Linux and macOS installation. It does not document an Android library, Android WebView replacement, Android SDK/NDK build, or Android ABI artifact suitable for this application.

Upstream project claims and supported platforms must be rechecked against the exact release before any CI dependency is added. Do not use an unpinned `latest` install in a reproducible build.

## Safe use in this project

A later, separately reviewed CI-only experiment may use Blood Browser on a Linux runner to exercise public web pages and compare broad HTML/JavaScript outcomes. Such tests would be supplementary and must not be treated as proof of Android WebView behaviour.

For Android browser regression coverage, continue to use the actual app on an emulator or device. In particular, Blood Browser CI results cannot validate:

- Android WebView desktop/mobile mode or viewport/User-Agent behaviour.
- Cloudflare or CAPTCHA verification in the installed Android app.
- Android cookies, third-party cookie policy, WebStorage, permissions, downloads, file chooser, SSL handling, or lifecycle.
- Wallet, dApp signing, credential storage, or native security boundaries.

If a future CI harness is added, pin an immutable upstream release and verify its checksum/signature, isolate it to a separate workflow, use only controlled test targets, and keep its artifacts and dependencies out of Gradle and APK packaging.

## Protected integration boundaries

This assessment does not authorize changes to `BrowserGatewayScreen.kt`, `MainScreen.kt`, `MainActivity.kt`, WebView configuration, desktop-mode scripts, User-Agent handling, Cloudflare/CAPTCHA handling, cookies/storage, navigation, or wallet/security code.

The existing Android BloodView migration remains a separate, feature-flagged UI/state experiment. Kotlin remains authoritative for Android WebView creation, navigation, cookies, storage, permissions, and lifecycle. The Kotlin browser remains the fallback until the Android BloodView path passes build and device regression tests.

## Upstream reference

- Repository: https://github.com/context-dot-dev/blood-browser
- README: https://github.com/context-dot-dev/blood-browser/blob/main/README.md
