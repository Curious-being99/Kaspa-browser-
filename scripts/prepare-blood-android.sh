#!/usr/bin/env bash
set -euo pipefail

# Blood v0.0.27 is pinned to this immutable upstream commit.
readonly BLOOD_REV="287764dca0fb63be83deeb61bfc2c147a5060112"
readonly BLOOD_ARCHIVE="https://codeload.github.com/anomalyco/blood/tar.gz/${BLOOD_REV}"
readonly ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
readonly OUT="${ROOT}/build/blood-upstream"
readonly TMP="$(mktemp -d)"
trap 'rm -rf "${TMP}"' EXIT

mkdir -p "${OUT}"
curl --proto '=https' --tlsv1.2 -fsSL "${BLOOD_ARCHIVE}" -o "${TMP}/blood.tar.gz"
tar -xzf "${TMP}/blood.tar.gz" -C "${TMP}"
SRC="$(find "${TMP}" -mindepth 1 -maxdepth 1 -type d -name 'blood-*' -print -quit)"
test -n "${SRC}"

# Keep the upstream directory layout intact: host C files use relative includes
# into pkg/ui and pkg/ui/mac.
rm -rf "${OUT}/pkg"
mkdir -p "${OUT}/pkg"
cp -a "${SRC}/pkg/ui" "${OUT}/pkg/ui"

# Copy the official Java View/editor classes into a generated source directory.
JAVA_OUT="${ROOT}/app/build/generated/bloodAndroid/java"
rm -rf "${JAVA_OUT}"
mkdir -p "${JAVA_OUT}/org/bloodlang/ui"
cp "${SRC}"/pkg/ui/android/java/org/bloodlang/ui/*.java "${JAVA_OUT}/org/bloodlang/ui/"

# Fail closed if the upstream snapshot changes the required Android host contract.
for required in \
  pkg/ui/android/AndroidApp.h \
  pkg/ui/android/host/native_activity.c \
  pkg/ui/android/host/view_jni.inc \
  pkg/ui/android/host/android_renderer.h \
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
  test -s "${OUT}/${required}" || {
    echo "::error::Pinned Blood Android source is missing: ${required}"
    exit 1
  }
done

test -s "${JAVA_OUT}/org/bloodlang/ui/BloodView.java"
test -s "${JAVA_OUT}/org/bloodlang/ui/BloodEditor.java"
echo "Prepared Blood v0.0.27 Android sources from ${BLOOD_REV}"
