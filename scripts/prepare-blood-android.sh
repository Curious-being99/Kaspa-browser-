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

# Keep the exact relative include layout expected by the official upstream C sources.
rm -rf "${PACKAGE}/pkg" "${PACKAGE}/mac" "${PACKAGE}/android"
mkdir -p "${PACKAGE}/pkg" "${PACKAGE}/mac" "${PACKAGE}/android/host"
cp "${SRC}/pkg/ui/ui_host_abi.h" "${PACKAGE}/pkg/"
cp "${SRC}/pkg/ui/ui_host_abi_gen.h" "${PACKAGE}/pkg/"
cp "${SRC}/pkg/ui/ui_clips.h" "${PACKAGE}/pkg/"
cp "${SRC}/pkg/ui/ui_icons.h" "${PACKAGE}/pkg/"
cp "${SRC}/pkg/ui/mac/ui_types.h" "${PACKAGE}/mac/"
cp "${SRC}/pkg/ui/android/AndroidApp.h" "${PACKAGE}/android/"
cp "${SRC}"/pkg/ui/android/host/* "${PACKAGE}/android/host/"

# Official BloodView and native editor classes are generated under build/ and
# are never committed as copied third-party source.
rm -rf "${GENERATED_JAVA}"
mkdir -p "${GENERATED_JAVA}/org/bloodlang/ui"
cp "${SRC}"/pkg/ui/android/java/org/bloodlang/ui/*.java "${GENERATED_JAVA}/org/bloodlang/ui/"

# Fail closed if the pinned upstream snapshot changes required integration files.
for required in \
  android/AndroidApp.h \
  android/host/native_activity.c \
  android/host/view_jni.inc \
  android/host/android_renderer.h \
  android/host/vulkan_android.c \
  android/host/vulkan_android.h \
  android/host/vulkan_text_android.c \
  android/host/vulkan_text_android.h \
  android/host/text_android.c \
  android/host/text_android.h \
  android/host/text_atlas_android.c \
  android/host/text_atlas_android.h \
  android/host/shaders_spv.h \
  android/host/shaders_text_spv.h \
  android/host/shaders_card_spv.h \
  pkg/ui_host_abi.h \
  pkg/ui_host_abi_gen.h \
  pkg/ui_clips.h \
  pkg/ui_icons.h \
  mac/ui_types.h; do
  test -s "${PACKAGE}/${required}" || {
    echo "::error::Pinned Blood Android source is missing: ${required}"
    exit 1
  }
done

test -s "${GENERATED_JAVA}/org/bloodlang/ui/BloodView.java"
test -s "${GENERATED_JAVA}/org/bloodlang/ui/BloodEditor.java"
echo "Prepared Blood v0.0.27 Android sources from ${BLOOD_REV}"
