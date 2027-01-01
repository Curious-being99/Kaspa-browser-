#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PACKAGE="${ROOT}/blood/android_app"
OUTPUT="${1:?usage: build-blood-android.sh OUTPUT_SO}"
OUTPUT="$(mkdir -p "$(dirname "$OUTPUT")" && cd "$(dirname "$OUTPUT")" && pwd)/$(basename "$OUTPUT")"

# Resolve Blood independently of the caller's PATH or Gradle daemon environment.
# The CI setup step also installs this pinned toolchain, but Gradle tasks can be
# invoked from other entry points; bootstrap it here if that installation is absent.
BLOOD_VERSION_REQUIRED="0.0.27"
BLOOD_SHA256="cf8ed8424b7a6bf28425c3464ba9f4d4c005bd0a3c424a14df612ece0e28878a"
BLOOD_CANDIDATES=()
if [[ -n "${BLOOD_BIN:-}" ]]; then
  BLOOD_CANDIDATES+=("$BLOOD_BIN")
fi
PATH_BLOOD="$(command -v blood || true)"
if [[ -n "$PATH_BLOOD" ]]; then
  BLOOD_CANDIDATES+=("$PATH_BLOOD")
fi
BLOOD_CANDIDATES+=("$HOME/.blood/blood" "$HOME/.blood/bin/blood")

BLOOD=""
for candidate in "${BLOOD_CANDIDATES[@]}"; do
  if [[ -x "$candidate" ]]; then
    BLOOD="$candidate"
    break
  fi
done

if [[ -z "$BLOOD" ]]; then
  command -v curl >/dev/null || { echo "::error::curl is required to bootstrap Blood." >&2; exit 1; }
  command -v sha256sum >/dev/null || { echo "::error::sha256sum is required to verify Blood." >&2; exit 1; }
  ARCHIVE="blood-${BLOOD_VERSION_REQUIRED}-linux-x86_64.tar.gz"
  URL="https://github.com/anomalyco/blood/releases/download/v${BLOOD_VERSION_REQUIRED}/${ARCHIVE}"
  TEMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/blood-${BLOOD_VERSION_REQUIRED}.XXXXXX")"
  trap 'rm -rf "$TEMP_DIR"' EXIT
  curl --proto '=https' --tlsv1.2 -fL "$URL" -o "$TEMP_DIR/$ARCHIVE"
  if [[ ! -s "$TEMP_DIR/$ARCHIVE" ]]; then
    echo "::error::Blood archive download is missing or empty: $TEMP_DIR/$ARCHIVE" >&2
    exit 1
  fi
  ACTUAL_SHA256="$(sha256sum "$TEMP_DIR/$ARCHIVE" | cut -d " " -f 1)"
  if [[ "$ACTUAL_SHA256" != "$BLOOD_SHA256" ]]; then
    echo "::error::Blood archive SHA-256 mismatch: expected $BLOOD_SHA256, got $ACTUAL_SHA256" >&2
    exit 1
  fi
  mkdir -p "$TEMP_DIR/extracted" "$HOME/.blood"
  tar -xzf "$TEMP_DIR/$ARCHIVE" -C "$TEMP_DIR/extracted"
  BOOTSTRAPPED_BLOOD="$(find "$TEMP_DIR/extracted" -type f -name blood -perm -u+x -print -quit)"
  BOOTSTRAPPED_SYSROOT="$(find "$TEMP_DIR/extracted" -type f -path '*/std-store/sysroot.k2' -print -quit)"
  if [[ -z "$BOOTSTRAPPED_BLOOD" || -z "$BOOTSTRAPPED_SYSROOT" ]]; then
    echo "::error::Verified Blood archive is missing its compiler or std-store." >&2
    find "$TEMP_DIR/extracted" -maxdepth 5 -type f -print >&2
    exit 1
  fi
  install -m 0755 "$BOOTSTRAPPED_BLOOD" "$HOME/.blood/blood"
  rm -rf "$HOME/.blood/std-store"
  cp -a "$(dirname "$BOOTSTRAPPED_SYSROOT")" "$HOME/.blood/std-store"
  BLOOD="$HOME/.blood/blood"
  "$BLOOD" --version | grep -F "$BLOOD_VERSION_REQUIRED" >/dev/null
fi

if [[ ! -x "$BLOOD" ]]; then
  echo "::error::Blood compiler path is not executable: $BLOOD" >&2
  exit 1
fi

VERSION="$("$BLOOD" --version)"
echo "Blood compiler: $VERSION"
if [[ "$VERSION" != *"$BLOOD_VERSION_REQUIRED"* ]]; then
  echo "::error::Expected Blood 0.0.27, got: $VERSION" >&2
  exit 1
fi

# Lock dependencies from the shared Blood workspace root. Locking from the
# android_app member alone can leave its external .Blood dependencies unresolved
# when Gradle invokes the package build directly.
WORKSPACE="${ROOT}/blood"
cd "$WORKSPACE"
"$BLOOD" pkg lock

cd "$PACKAGE"

# The app manifest links Android NativeActivity/Vulkan C sources in Ffi.common.
# Blood's native test runner targets the Linux CI host, so it must not compile
# those Android-only sources with the host cc (which has no Android NDK headers).
# Run the unchanged Blood tests from an isolated copy with the same dependencies
# and FFI symbol declarations, but without the Android-only native link inputs.
TEST_WORKSPACE="$(mktemp -d "${TMPDIR:-/tmp}/kazium-blood-tests.XXXXXX")"
TEST_PACKAGE="$TEST_WORKSPACE/android_app"
cleanup() {
  rm -rf "$TEST_WORKSPACE"
  if [[ -n "${TEMP_DIR:-}" ]]; then rm -rf "$TEMP_DIR"; fi
}
trap cleanup EXIT
mkdir -p "$TEST_PACKAGE" "$TEST_WORKSPACE/browser_core"
cp -a "$PACKAGE/." "$TEST_PACKAGE/"
cp -a "${ROOT}/blood/browser_core/." "$TEST_WORKSPACE/browser_core/"
cat > "$TEST_WORKSPACE/workspace.blood" <<'BLOOD_TEST_WORKSPACE'
Workspace {
    toolchain: "0.0.27"
    members: ["browser_core", "android_app"]
}
BLOOD_TEST_WORKSPACE
cat > "$TEST_PACKAGE/package.blood" <<'BLOOD_TEST_MANIFEST'
Package {
    name: "kazium_blood_browser"
    entry: "kazium_blood_browser.main"
    deps: [
        Dep { name: "ui", source: .Blood, allow_ffi: true, allow_callbacks: ["blood_ui_live_relayout_cb"] },
        Dep { name: "ui.android", source: .Blood, allow_ffi: true },
        Dep { name: "browser_core", source: .Path { path: "../browser_core" } },
    ]
    ffi: Ffi {
        symbols: [
            "JNI_OnLoad",
            "blood_browser_dispatch",
            "blood_android_register_view",
            "blood_android_open",
            "blood_android_close",
            "blood_android_event",
            "blood_android_snapshot",
            "blood_android_service_request",
            "Java_com_example_blood_BloodBrowserHostView_nativeBindHost",
            "Java_com_example_blood_BloodBrowserHostView_nativeUnbindHost",
        ]
    }
}
BLOOD_TEST_MANIFEST
(
  # Register both copied packages as members before resolving the workspace
  # dependency. A standalone android_app directory cannot resolve ../browser_core.
  cd "$TEST_WORKSPACE"
  "$BLOOD" pkg lock
  # Run the browser_core package tests explicitly; testing android_app alone
  # does not guarantee dependency-package tests are executed.
  cd "$TEST_WORKSPACE/browser_core"
  "$BLOOD" test
  cd "$TEST_PACKAGE"
  "$BLOOD" test
)

# The production package remains untouched and is checked/built with its full
# Android C23/Vulkan host link configuration and Android NDK target.
cd "$PACKAGE"
"$BLOOD" check kazium_blood_browser.main
"$BLOOD" build kazium_blood_browser.main --emit cdylib --target android-arm64 -o "$OUTPUT"
test -s "$OUTPUT"

NDK_BIN="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "$NDK_BIN" ]]; then
  echo "::error::ANDROID_NDK_HOME or ANDROID_NDK_ROOT must be set." >&2
  exit 1
fi
HOST_TAG="linux-x86_64"
LLVM_NM="$NDK_BIN/toolchains/llvm/prebuilt/$HOST_TAG/bin/llvm-nm"
if [[ ! -x "$LLVM_NM" ]]; then
  echo "::error::NDK llvm-nm not found: $LLVM_NM" >&2
  exit 1
fi

"$LLVM_NM" -D --defined-only "$OUTPUT" > "${OUTPUT}.symbols"
# blood_android_register_view is an internal C helper called by JNI_OnLoad; upstream does not
# mark it for dynamic export, so verify only the public Blood/JNI entrypoints here.
symbols=(
  ANativeActivity_onCreate
  JNI_OnLoad
  blood_android_open
  blood_android_close
  blood_android_event
  blood_android_snapshot
)
for symbol in "${symbols[@]}"; do
  if ! grep -Eq "[[:space:]]${symbol}$" "${OUTPUT}.symbols"; then
    echo "::error::Blood Android library is missing required export: $symbol" >&2
    cat "${OUTPUT}.symbols" >&2
    exit 1
  fi
done
rm -f "${OUTPUT}.symbols"
echo "Built and verified Blood Android library: $OUTPUT"
