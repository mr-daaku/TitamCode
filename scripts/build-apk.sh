#!/usr/bin/env bash
# Builds TitanCode APK and stores it at apk/TitanCode-v<VERSION>.apk without overwriting old APKs.
# Usage: bash scripts/build-apk.sh [--artifacts <dir>]
set -euo pipefail

ARTIFACTS_DIR=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --artifacts)
      ARTIFACTS_DIR="${2:-}"
      shift 2
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 1
      ;;
  esac
done

VERSION=$(tr -d '[:space:]' < VERSION)
mkdir -p apk

TARGET="apk/TitanCode-v${VERSION}.apk"
if [ -f "$TARGET" ]; then
  echo "Refusing to overwrite existing $TARGET. Run node scripts/bump-version.mjs first."
  exit 1
fi

if [ -n "$ARTIFACTS_DIR" ]; then
  echo "Staging prebuilt artifacts from $ARTIFACTS_DIR..."
  if [ -d "$ARTIFACTS_DIR/jniLibs" ]; then
    mkdir -p app/src/main/jniLibs
    cp -r "$ARTIFACTS_DIR/jniLibs/." app/src/main/jniLibs/
  fi
  if [ -d "$ARTIFACTS_DIR/rootfs" ]; then
    mkdir -p app/src/main/assets/rootfs
    cp -r "$ARTIFACTS_DIR/rootfs/." app/src/main/assets/rootfs/
  fi
  if [ -f "$ARTIFACTS_DIR/sha256sums.txt" ]; then
    (cd "$ARTIFACTS_DIR" && sha256sum -c sha256sums.txt)
  fi
fi

if [ -n "${STORE_PASSWORD:-}" ] && [ -n "${KEY_PASSWORD:-}" ]; then
  ./gradlew assembleRelease
  APK_SRC="app/build/outputs/apk/release/app-release.apk"
  if [ ! -f "$APK_SRC" ]; then
    APK_SRC="app/build/outputs/apk/release/app-release-unsigned.apk"
  fi
else
  ./gradlew assembleDebug
  APK_SRC="app/build/outputs/apk/debug/app-debug.apk"
fi

cp "$APK_SRC" "$TARGET"
echo "Stored APK at $TARGET ($(du -h "$TARGET" | awk '{print $1}'))"
