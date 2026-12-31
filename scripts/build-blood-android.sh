#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PACKAGE="${ROOT}/blood/android_app"
OUTPUT="${1:?usage: build-blood-android.sh OUTPUT_SO}"
OUTPUT="$(mkdir -p "$(dirname "$OUTPUT")" && cd "$(dirname "$OUTPUT")" && pwd)/$(basename "$OUTPUT")"

BLOOD="${BLOOD_BIN:-}"
if [[ -z "$BLOOD" ]]; then
  BLOOD="$(command -v blood || true)"
fi
if [[ -z "$BLOOD" || ! -x "$BLOOD" ]]; then
  echo "::error::Blood compiler 0.0.27 not found. Install it or set BLOOD_BIN." >&2
  exit 1
fi

VERSION="$("$BLOOD" --version)"
echo "Blood compiler: $VERSION"
if [[ "$VERSION" != *"0.0.27"* ]]; then
  echo "::error::Expected Blood 0.0.27, got: $VERSION" >&2
  exit 1
fi

cd "$PACKAGE"
"$BLOOD" pkg lock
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
