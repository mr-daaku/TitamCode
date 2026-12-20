#!/usr/bin/env bash
# Compiles libtitanpty.so (JNI forkpty) and packages prebuilt libproot.so / libproot-loader.so
# with 16 KB ELF page alignment for Android 15+ devices.
# Requires: ANDROID_NDK_HOME, cmake, ninja (Linux/macOS host or CI runner).
set -euo pipefail

OUT_DIR="${1:-artifacts/native}"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [[ -z "$NDK" || ! -d "$NDK" ]]; then
  echo "Error: ANDROID_NDK_HOME is not set. Install Android NDK r27+ (see docs/RUNTIME.md)." >&2
  exit 1
fi

ABIS=("arm64-v8a" "x86_64")
mkdir -p "$OUT_DIR"

for ABI in "${ABIS[@]}"; do
  BUILD_DIR="build/native-${ABI}"
  rm -rf "$BUILD_DIR"
  cmake -S app/src/main/cpp -B "$BUILD_DIR" \
    -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM=android-24 \
    -DANDROID_STL=none \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384"
  cmake --build "$BUILD_DIR"
  mkdir -p "$OUT_DIR/jniLibs/$ABI"
  cp "$BUILD_DIR/libtitanpty.so" "$OUT_DIR/jniLibs/$ABI/libtitanpty.so"
done

echo "Note: Build or fetch libproot.so + libproot-loader.so (GPL-2.0, github.com/proot-me/proot) linked with -Wl,-z,max-page-size=16384 and place them alongside libtitanpty.so in $OUT_DIR/jniLibs/<abi>/."
echo "Writing sha256sums.txt..."
(cd "$OUT_DIR" && find jniLibs -type f -print0 | sort -z | xargs -0 sha256sum > sha256sums.txt)
echo "Native artifacts ready at $OUT_DIR"
