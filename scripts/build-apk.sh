#!/usr/bin/env bash
set -euo pipefail

VERSION=$(tr -d '[:space:]' < VERSION)
mkdir -p apk

TARGET="apk/TitanCode-v${VERSION}.apk"
if [ -f "$TARGET" ]; then
  echo "Refusing to overwrite existing $TARGET. Run node scripts/bump-version.mjs first."
  exit 1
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
echo "Stored APK at $TARGET"
