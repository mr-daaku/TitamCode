#!/usr/bin/env bash
# Builds TitanCode APK and stores it at apk/TitanCode-v<VERSION>.apk without overwriting old APKs.
# Usage: bash scripts/build-apk.sh [--artifacts <dir>] [--force]
set -euxo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

ARTIFACTS_DIR=""
FORCE=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --artifacts)
      ARTIFACTS_DIR="${2:-}"
      if [[ -z "$ARTIFACTS_DIR" ]]; then
        echo "Error: --artifacts requires a directory argument." >&2
        exit 1
      fi
      shift 2
      ;;
    --force)
      FORCE=1
      shift
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 1
      ;;
  esac
done

VERSION="$(tr -d '[:space:]' < VERSION)"
mkdir -p apk

TARGET="apk/TitanCode-v${VERSION}.apk"
if [[ -f "$TARGET" && "$FORCE" -ne 1 ]]; then
  echo "Refusing to overwrite existing $TARGET. Run node scripts/bump-version.mjs first (or pass --force)." >&2
  exit 1
fi

if [[ -n "$ARTIFACTS_DIR" ]]; then
  echo "==> Staging prebuilt artifacts from $ARTIFACTS_DIR..."
  if [[ -d "$ARTIFACTS_DIR/jniLibs" ]]; then
    mkdir -p app/src/main/jniLibs
    cp -a "$ARTIFACTS_DIR/jniLibs/." app/src/main/jniLibs/
  fi
  if [[ -d "$ARTIFACTS_DIR/rootfs" ]]; then
    mkdir -p app/src/main/assets/rootfs
    cp -a "$ARTIFACTS_DIR/rootfs/." app/src/main/assets/rootfs/
  fi
  if [[ -f "$ARTIFACTS_DIR/sha256sums.txt" ]]; then
    (cd "$ARTIFACTS_DIR" && sha256sum -c sha256sums.txt)
  fi
fi

# Report bundled runtime status clearly
echo "==> Checking bundled runtime artifacts:"
for so in libtitanpty.so libproot.so libproot-loader.so; do
  if [[ -s "app/src/main/jniLibs/arm64-v8a/$so" ]]; then
    echo "    [OK] app/src/main/jniLibs/arm64-v8a/$so ($(du -h "app/src/main/jniLibs/arm64-v8a/$so" | awk '{print $1}'))"
  else
    echo "    [MISSING] app/src/main/jniLibs/arm64-v8a/$so"
  fi
done
ROOTFS_ASSET_DIR="app/src/main/assets/rootfs"
HAS_ROOTFS_BEFORE=0
if [[ -d "$ROOTFS_ASSET_DIR" ]]; then
  if ls "$ROOTFS_ASSET_DIR"/*.tar.xz "$ROOTFS_ASSET_DIR"/*.part-* >/dev/null 2>&1; then
    HAS_ROOTFS_BEFORE=1
    echo "    [OK] Rootfs assets staged BEFORE Gradle:"
    ls -lh "$ROOTFS_ASSET_DIR"
  fi
fi
if [[ "$HAS_ROOTFS_BEFORE" -eq 0 ]]; then
  echo "    [MISSING] $ROOTFS_ASSET_DIR/debian-trixie-arm64.tar.xz (or .part-*)"
fi

# Ensure clean CI runners have a valid debug keystore if building debug
if [[ -z "${STORE_PASSWORD:-}" || -z "${KEY_PASSWORD:-}" ]]; then
  if [[ ! -f "debug.keystore" ]]; then
    echo "==> Generating debug.keystore for clean runner..."
    keytool -genkeypair -v \
      -keystore debug.keystore \
      -storepass android \
      -alias androiddebugkey \
      -keypass android \
      -keyalg RSA \
      -keysize 2048 \
      -validity 10000 \
      -dname "CN=Android Debug,O=Android,C=US"
  fi
  ./gradlew assembleDebug
  APK_SRC="app/build/outputs/apk/debug/app-debug.apk"
else
  ./gradlew assembleRelease
  APK_SRC="app/build/outputs/apk/release/app-release.apk"
  if [[ ! -f "$APK_SRC" ]]; then
    APK_SRC="app/build/outputs/apk/release/app-release-unsigned.apk"
  fi
fi

if [[ ! -f "$APK_SRC" ]]; then
  echo "Error: expected APK not found at $APK_SRC" >&2
  exit 1
fi

cp "$APK_SRC" "$TARGET"
(cd apk && sha256sum "$(basename "$TARGET")" > "$(basename "$TARGET").sha256")

if command -v unzip >/dev/null 2>&1; then
  echo "==> Checking rootfs entries inside $TARGET:"
  if unzip -l "$TARGET" | grep rootfs; then
    unzip -lv "$TARGET" | grep rootfs || true
  elif [[ "$HAS_ROOTFS_BEFORE" -eq 1 ]]; then
    echo "Error: rootfs was staged in $ROOTFS_ASSET_DIR before Gradle but is MISSING inside $TARGET!" >&2
    exit 1
  else
    echo "    (none bundled in this APK)"
  fi
fi

APK_BYTES="$(wc -c < "$TARGET")"
APK_HUMAN="$(du -h "$TARGET" | awk '{print $1}')"
echo "==> Stored APK at $TARGET ($APK_HUMAN, ${APK_BYTES} bytes)"

# GitHub file size limit is 100 MB (104857600 bytes)
if (( APK_BYTES > 104857600 )); then
  echo "WARNING: $TARGET exceeds 100 MB ($APK_HUMAN). Do NOT commit it to git; publish via GitHub Release / workflow artifact only."
fi
