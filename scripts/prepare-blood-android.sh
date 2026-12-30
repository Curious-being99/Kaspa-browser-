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
cp -a "${SRC}/pkg/ui" "${PACKAGE}/pkg/ui"

# The pinned Android Surface wraps ui.ios.Surface, whose Scene field is
# private. Add the routing adapter inside ui.ios (where that field is visible),
# then expose it through the Android wrapper. This avoids reaching through a
# private field from the application package.
readonly IOS_BLOOD="${PACKAGE}/pkg/ui/ios/surface.blood"
readonly ANDROID_BLOOD="${PACKAGE}/pkg/ui/android/android.blood"
if ! grep -Fq 'pub fn Surface.route_with<A, Msg: std.Clone + std.Storable>' "${IOS_BLOOD}"; then
  cat >> "${IOS_BLOOD}" <<'BLOOD_IOS_SURFACE_ROUTE_ADAPTER'

/// Route one host event through the retained iOS scene. Kept here so the
/// private Scene field remains encapsulated within ui.ios.
pub fn Surface.route_with<A, Msg: std.Clone + std.Storable>(
    mut s: Surface<Msg>,
    mut app: A,
    ev: ui.engine.HostEvent,
    draw: |A, mut ui.View<Msg>| -> () from { draw },
    on: |mut A, move Msg, move ui.Cmds<Msg>| -> ui.Cmds<Msg> from { w, on },
) {
    route_with(mut s.window, mut app, ev, draw, on)
}
BLOOD_IOS_SURFACE_ROUTE_ADAPTER
fi
if ! grep -Fq 'pub fn Surface.route_with<A, Msg: std.Clone + std.Storable>' "${ANDROID_BLOOD}"; then
  cat >> "${ANDROID_BLOOD}" <<'BLOOD_ANDROID_SURFACE_ROUTE_ADAPTER'

/// Route one host event through the retained Android Surface.
pub fn Surface.route_with<A, Msg: std.Clone + std.Storable>(
    mut s: Surface<Msg>,
    mut app: A,
    ev: ui.engine.HostEvent,
    draw: |A, mut ui.View<Msg>| -> () from { draw },
    on: |mut A, move Msg, move ui.Cmds<Msg>| -> ui.Cmds<Msg> from { w, on },
) {
    s.inner.route_with(mut app, ev, draw, on)
}
BLOOD_ANDROID_SURFACE_ROUTE_ADAPTER
fi

# Native linker inputs must be owned by this application package. Blood rejects
# C source paths that enter the nested pkg/ui dependency directory. Keep the
# dependency tree intact for Blood imports, and mirror it under native/ui so
# relative C includes resolve without linking through a nested package path.
rm -rf "${PACKAGE}/native"
mkdir -p "${PACKAGE}/native"
cp -a "${PACKAGE}/pkg/ui" "${PACKAGE}/native/ui"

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
