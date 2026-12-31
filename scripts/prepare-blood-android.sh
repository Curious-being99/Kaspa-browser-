#!/usr/bin/env bash
set -euo pipefail

# Blood v0.0.27 is pinned to this immutable upstream commit.
readonly BLOOD_REV="287764dca0fb63be83deeb61bfc2c147a5060112"
readonly BLOOD_ARCHIVE="https://codeload.github.com/anomalyco/blood/tar.gz/${BLOOD_REV}"
readonly ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
readonly PACKAGE="${ROOT}/blood/android_app"
readonly GENERATED_JAVA="${ROOT}/app/build/generated/bloodAndroid/java"
readonly TMP="$(mktemp -d)"
trap 'rm -rf "${TMP}"' EXIT

curl --proto '=https' --tlsv1.2 -fsSL "${BLOOD_ARCHIVE}" -o "${TMP}/blood.tar.gz"
tar -xzf "${TMP}/blood.tar.gz" -C "${TMP}"
SRC="$(find "${TMP}" -mindepth 1 -maxdepth 1 -type d -name 'blood-*' -print -quit)"
test -n "${SRC}"

# Preserve the full upstream pkg/ui tree so every relative C include and generated
# UI ABI header resolves exactly as it does in the Blood repository.
rm -rf "${PACKAGE}/pkg"
mkdir -p "${PACKAGE}/pkg"
cp -a "$SRC/pkg/ui" "$PACKAGE/pkg/ui"

# The pinned Android host already implements the image ABI. Expose it through
# retained Surface APIs without accessing private fields or adding a second JNI ABI.
python3 - "$PACKAGE/pkg/ui" <<'PY'
from pathlib import Path
import sys

root = Path(sys.argv[1])

def patch_file(relative, anchor, replacement, label):
    path = root / relative
    source = path.read_text(encoding="utf-8")
    count = source.count(anchor)
    if count != 1:
        raise SystemExit(
            f"::error::Pinned Blood {label} patch expected one anchor, found {count}: {relative}"
        )
    path.write_text(source.replace(anchor, replacement, 1), encoding="utf-8")

shell_anchor = "pub fn Window.upload_image(mut sh: ui.Window, rgba: [u8], w: u64, h: u64) -> ui.ImageId needs { ui.WindowHost } {"
shell_replacement = """/// Uploads RGBA8 pixels to an explicitly borrowed Android host handle.
/// The retained Android surface borrows its native handle only during frame/event calls.
pub fn Window.upload_image_for_host(mut sh: ui.Window, host: u64, rgba: [u8], w: u64, h: u64) -> ui.ImageId needs { ui.WindowHost } {
    if host == 0u64 || w == 0u64 || h == 0u64 || w > 4096u64 || h > 4096u64 || w * h > 16777216u64 {
        return ui.ImageId.none()
    }
    if rgba.len() != w * h * 4u64 { return ui.ImageId.none() }
    let raw = ui.WindowHost.image(host, 0u64, rgba, w, h)
    if raw == 0u64 { return ui.ImageId.none() }
    let out = ui.ImageId { raw: raw.to_u32() }
    note_window_image_write(mut sh.core, ui.ImageId.none(), out)
    out
}

/// Releases an image uploaded through the explicit Android host handle.
pub fn Window.release_image_for_host(mut sh: ui.Window, host: u64, id: ui.ImageId) -> bool needs { ui.WindowHost } {
    if host == 0u64 || id.is_none() || id.is_external() { return false }
    if ui.WindowHost.release_image(host, id.raw.to_u64()) != 1u64 { return false }
    note_window_image_release(mut sh.core, id)
    true
}

pub fn Window.upload_image(mut sh: ui.Window, rgba: [u8], w: u64, h: u64) -> ui.ImageId needs { ui.WindowHost } {"""
patch_file("window/shell.blood", shell_anchor, shell_replacement, "Window image-host")

ios_anchor = """pub fn Surface.new<Msg>(capacity: u64, theme: ui.tokens.Theme) -> Surface<Msg> {
    let shell = ui.Window.headless(theme)
    disable_ghost_images(mut shell.core)
    Surface<Msg> {
        window: ui.Scene.open<Msg>(capacity, 1.0, 1.0)
        shell: move shell
    }
}
"""
ios_replacement = ios_anchor + """
/// Uploads image pixels using the host handle borrowed by the current Android frame.
pub fn Surface.upload_image_for_host<Msg>(mut s: Surface<Msg>, host: u64, rgba: [u8], w: u64, h: u64) -> ui.ImageId needs { ui.WindowHost } {
    s.shell.upload_image_for_host(host, rgba, w, h)
}

/// Releases an image from the same borrowed Android host.
pub fn Surface.release_image_for_host<Msg>(mut s: Surface<Msg>, host: u64, id: ui.ImageId) -> bool needs { ui.WindowHost } {
    s.shell.release_image_for_host(host, id)
}
"""
patch_file("ios/surface.blood", ios_anchor, ios_replacement, "iOS surface image-host")

android_anchor = """pub fn Surface.new<Msg>(capacity: u64, theme: ui.tokens.Theme) -> Surface<Msg> {
    let inner = ui.ios.Surface.new<Msg>(capacity, theme)
    inner.path_breaks = true
    inner.window.escape_keeps_pointer_focus = true
    inner.window.slab.shown.rotation_supported = true
    inner.window.slab.prev.rotation_supported = true
    inner.window.slab.shown.snap_scaled_text_origin = true
    inner.window.slab.prev.snap_scaled_text_origin = true
    inner.window.slab.shown.focus_state_layer = true
    inner.window.slab.prev.focus_state_layer = true
    Surface<Msg> { inner: move inner }
}
"""
android_replacement = android_anchor + """
/// Uploads RGBA8 image data through the active Android host WindowHost ABI.
pub fn Surface.upload_image<Msg>(mut s: Surface<Msg>, handle: u64, rgba: [u8], w: u64, h: u64) -> ui.ImageId needs { ui.WindowHost } {
    s.inner.upload_image_for_host(handle, rgba, w, h)
}

/// Releases an image uploaded by Surface.upload_image.
pub fn Surface.release_image<Msg>(mut s: Surface<Msg>, handle: u64, id: ui.ImageId) -> bool needs { ui.WindowHost } {
    s.inner.release_image_for_host(handle, id)
}
"""
patch_file("android/android.blood", android_anchor, android_replacement, "Android Surface image-host")

host = root / "android/host/native_activity.c"
native = host.read_text(encoding="utf-8")
for symbol in ("blood_ui_image(", "blood_ui_image_release("):
    if symbol not in native:
        raise SystemExit(f"::error::Pinned Blood Android host is missing image ABI symbol: {symbol}")
print("Exposed pinned Blood Android Surface image upload/release using the existing WindowHost ABI")
PY

# Use the pinned upstream ui.android.route_with API directly; do not patch
# or synthesize an adapter into the downloaded dependency sources.

# Stage only the Android C23 host and the exact headers it includes into
# this application package. Blood rejects native linker inputs beneath pkg/ui
# (a nested dependency package), so do not point c_sources at pkg/ui or mirror
# the whole UI package. Preserve upstream relative include paths:
# android/host/../AndroidApp.h and android/host/../../ui_*.h.
rm -rf "${PACKAGE}/android_host"
mkdir -p "${PACKAGE}/android_host/android"
cp -a "${PACKAGE}/pkg/ui/android/host" "${PACKAGE}/android_host/android/host"
cp "${PACKAGE}/pkg/ui/android/AndroidApp.h" "${PACKAGE}/android_host/android/AndroidApp.h"
for header in ui_clips.h ui_icons.h ui_host_abi.h ui_host_abi_gen.h ui_ime.h; do
  test -s "${PACKAGE}/pkg/ui/${header}"
  cp "${PACKAGE}/pkg/ui/${header}" "${PACKAGE}/android_host/${header}"
done
mkdir -p "${PACKAGE}/android_host/mac"
cp "${PACKAGE}/pkg/ui/mac/ui_types.h" "${PACKAGE}/android_host/mac/ui_types.h"

# Official BloodView and native editor classes are generated under build/ and
# are never committed as copied third-party source.
rm -rf "${GENERATED_JAVA}"
mkdir -p "${GENERATED_JAVA}/org/bloodlang/ui"
cp "${SRC}"/pkg/ui/android/java/org/bloodlang/ui/*.java "${GENERATED_JAVA}/org/bloodlang/ui/"

# Fail closed if the pinned upstream snapshot changes required integration files.
for required in \
  pkg/ui/android/AndroidApp.h \
  pkg/ui/android/host/native_activity.c \
  pkg/ui/android/host/view_jni.inc \
  pkg/ui/android/host/android_renderer.h \
  pkg/ui/android/host/font_assets.h \
  pkg/ui/android/host/image_store.h \
  pkg/ui/android/host/a11y_announce.h \
  pkg/ui/android/host/vulkan_android.c \
  pkg/ui/android/host/vulkan_android.h \
  pkg/ui/android/host/vulkan_text_android.c \
  pkg/ui/android/host/vulkan_text_android.h \
  pkg/ui/android/host/text_android.c \
  pkg/ui/android/host/text_android.h \
  pkg/ui/android/host/text_atlas_android.c \
  pkg/ui/android/host/text_atlas_android.h \
  pkg/ui/android/host/shaders_spv.h \
  pkg/ui/android/host/shaders_text_spv.h \
  pkg/ui/android/host/shaders_card_spv.h \
  pkg/ui/ui_host_abi.h \
  pkg/ui/ui_host_abi_gen.h \
  pkg/ui/ui_clips.h \
  pkg/ui/ui_icons.h \
  pkg/ui/mac/ui_types.h; do
  test -s "${PACKAGE}/${required}" || {
    echo "::error::Pinned Blood Android source is missing: ${required}"
    exit 1
  }
done

test -s "${GENERATED_JAVA}/org/bloodlang/ui/BloodView.java"
test -s "${GENERATED_JAVA}/org/bloodlang/ui/BloodEditor.java"
echo "Prepared Blood v0.0.27 Android sources from ${BLOOD_REV}"
