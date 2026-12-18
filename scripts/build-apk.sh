#!/usr/bin/env bash
set -euo pipefail

VERSION=$(tr -d '[:space:]' < VERSION)
mkdir -p apk

./gradlew assembleRelease

APK_SRC="app/build/outputs/apk/release/app-release.apk"
if [ ! -f "$APK_SRC" ]; then
  APK_SRC="app/build/outputs/apk/release/app-release-unsigned.apk"
fi

TARGET="apk/TitanCode-v${VERSION}.apk"
if [ -f "$TARGET" ]; then
  echo "Refusing to overwrite existing $TARGET. Run node scripts/bump-version.mjs first."
  exit 1
fi

cp "$APK_SRC" "$TARGET"
echo "Stored release APK at $TARGET"
