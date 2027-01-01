# Kazium Blood-First Browser Architecture

**Status:** Architecture contract for the Blood migration  
**Applies to:** `blood/browser_core`, `blood/android_app`, Android adapters, and PR #180  
**Pinned migration toolchain:** Blood 0.0.27 until an explicit, tested toolchain upgrade

## Architectural decision

Kazium is a Blood-first browser application. Blood owns browser behavior, logical state, policy, and the browser-facing standard-library interfaces. Android supplies platform integration during the migration. Android System WebView (Chromium/Blink) is a replaceable rendering backend, not the definition or owner of the browser.

The six phases below are an ordered migration plan, not a claim that all six capabilities already exist. A phase is complete only when its acceptance criteria and tests pass.

## Ownership rules

- **Blood owns:** browser session and tab state, navigation intent and policy, URL/search resolution, history semantics, bookmarks, shortcuts, home/news presentation state, menu and settings workflows, downloads policy, permission decisions, profile semantics, storage contracts, cache policy, and backend selection.
- **Rendering backend owns only:** translating Blood's renderer contract into backend operations and reporting renderer observations/events. Chromium-specific types must not leak into browser-core state or policy.
- **Android adapter owns temporarily:** Android lifecycle, platform permissions, Android view/window integration, OS share/install/custom-tab handoff, and the current WebView implementation. It is an adapter, not a second browser state machine.
- **Wallet boundary:** existing Kaspa wallet implementation and signing/security flows remain untouched by this migration.
- **Compatibility:** preserve `minSdk 24`; API 24–27 keep the existing Kotlin UI fallback until the Blood UI has a supported runtime there. API 28+ may use the Blood UI only when its runtime is available and verified.
- **Desktop mode:** preserve the working implementation and its current owner. Do not change the desktop viewport behavior as part of browser-core migration.

## Phase 1 — Blood-owned interfaces and state contracts

Create and test the canonical Blood browser model before moving more UI or platform code. Contracts must cover:

1. Browser session and tab identity, ordering, selection, creation, close, suspension, and restoration.
2. Navigation requests, URL-versus-search intent, navigation lifecycle, history entries, and back/forward capability.
3. Profiles and privacy boundaries (regular and private/stealth contexts).
4. Shortcuts, bookmarks, home preferences, news/feed items, and menu/settings actions.
5. Renderer lifecycle and events through a backend-neutral contract.
6. Storage, network, downloads, permissions, and resource lifecycle requests/results.
7. Versioned host/backend messages with request IDs, explicit success/failure, bounded payloads, and forward-compatible handling.

**Boundary rule:** platform observations may enter through adapters; browser policy and canonical logical state must not be duplicated in Kotlin. Do not invent Blood standard-library calls or compiler syntax: pin contracts to APIs verified against the selected Blood toolchain.

**Exit gate:** Blood package tests cover valid/invalid transitions, stable identities, event ordering, serialization compatibility, and error paths. The Android adapter can be replaced in tests by a fake backend without changing browser-core state or policy.

## Phase 2 — Move existing browser workflows into Blood

Move the complete existing user-facing browser workflows, preserving behavior and persisted user data:

- All built-in shortcuts and icons, including kaspa.org; custom shortcut add/edit/remove and persistence.
- Home screen, speed dial visibility/scroll behavior, news feed, filters, thumbnails, and video cards.
- Address/search bar, URL/search resolution, navigation controls, tabs, tab switching/closing, reload, and history.
- Every three-dot menu action, settings, themes, bookmarks, passwords/passkeys entry points, QR, share, translate, reader mode, desktop site, downloads, and permissions.
- Existing browser interactions and state synchronization, including restoration after process death.

Each migrated workflow must have Blood-level state/action tests and Android integration tests. A Kotlin fallback may remain for unsupported Android versions, but it must consume the same versioned contracts rather than independently redefining browser behavior.

**Exit gate:** a feature-parity checklist is green; no existing shortcut, menu action, or persisted browser data is silently dropped.

## Phase 3 — Isolate Chromium behind a rendering backend interface

Define a backend-neutral renderer contract for create/destroy, load, stop, reload, back/forward, evaluate only explicitly permitted operations, lifecycle, viewport configuration, renderer events, navigation decisions, and state capture/restore.

Implement the current Android System WebView integration as the first adapter. Keep WebView classes, AndroidX WebKit types, Chromium feature flags, and renderer-specific workarounds inside that adapter. Blood browser-core code must depend only on the contract.

**Exit gate:** browser-core tests run against a fake renderer; the Android WebView adapter passes navigation, tabs, cookies/profile isolation, desktop mode, Cloudflare/challenge, lifecycle, and restore tests. Replacing the adapter does not require changing Blood browser policy or UI state.

## Phase 4 — Move browser services behind Blood's standard library

Implement Blood-owned service APIs and adapters for:

- Durable browser storage and migrations.
- Cookies, origin storage, cache, and profile isolation.
- Networking, DNS/resolution, requests, redirects, certificates, and policy hooks.
- History, bookmarks, downloads, and resource scheduling.
- Resource lifecycle, quotas, eviction, cancellation, and observability.

During transition, Android/Chromium services may implement adapters. Do not claim browser-wide DNS, proxy, cookie, or storage ownership until all relevant traffic and state paths actually use the Blood service. Security-sensitive operations must fail safely and preserve origin/profile boundaries.

**Exit gate:** service contract tests pass independently; Android adapters pass conformance tests; data migration is reversible and does not lose existing user data.

## Phase 5 — Retire transitional Android/Kotlin browser dependencies

Replace Android/Kotlin browser-specific dependencies only when Blood provides equivalent, tested platform capabilities. Keep Kotlin where it is genuinely required as an Android OS adapter. Do not remove compatibility fallback prematurely.

**Exit gate:** supported API levels pass clean install, upgrade, process-death restore, permissions, downloads, media, passkeys, privacy/profile isolation, and accessibility tests. The wallet remains unchanged.

## Phase 6 — Develop and validate a native Blood rendering engine

Build the native renderer as an independent backend implementing the same contract. Validate HTML parsing, CSS layout, JavaScript/Wasm strategy, graphics/compositing, fonts, media, accessibility, security boundaries, and web compatibility. Use standards-based conformance suites and real-world site testing. Run Chromium and the native backend in parallel during evaluation.

**Exit gate:** native backend meets documented compatibility, security, performance, and stability thresholds on supported Android devices. Chromium is removed only after measured parity and a migration/recovery plan; never merely because the native backend compiles.

## Cross-phase invariants

- No hardcoded fake browser data or placeholder success responses.
- No speculative Blood APIs: verify against the pinned compiler and standard library.
- No breaking persisted-data changes without versioned migration and rollback.
- No hidden Kotlin-owned duplicate browser state machines.
- No Chromium-specific API leakage into Blood browser-core contracts.
- Preserve the working desktop-mode behavior and existing wallet code.
- Report build, unit-test, integration-test, and physical-device results separately. A successful compile is not proof of runtime behavior.

## Current implementation reality

The existing `blood/browser_core/state.blood` is an initial logical tab-state model, not yet the complete Phase 1 contract. The existing `blood/android_app` UI and Android coordinator still contain transitional host commands and WebView-specific integration. This document defines the target and phase gates; it does not represent Phases 1–6 as completed.
