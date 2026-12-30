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
