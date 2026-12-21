#!/usr/bin/env bash
# Builds libtitanpty.so (JNI forkpty), libproot.so, and libproot-loader.so (termux/proot, GPL-2.0)
# for Android arm64-v8a with 16 KB ELF page-size alignment.
# Requires: ANDROID_NDK_HOME (r27+), cmake (3.22+), ninja, git, curl, make, tar.
# Usage: bash scripts/build-native.sh [OUT_DIR]
#   OUT_DIR defaults to app/src/main/jniLibs (writes <OUT_DIR>/<abi>/*.so).
set -euxo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_DIR="${1:-$ROOT_DIR/app/src/main/jniLibs}"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
API_LEVEL="${ANDROID_API_LEVEL:-24}"
ABIS_STR="${BUILD_ABIS:-arm64-v8a}"
read -r -a ABIS <<< "$ABIS_STR"

TALLOC_VERSION="${TALLOC_VERSION:-2.4.2}"
TALLOC_URL="https://www.samba.org/ftp/talloc/talloc-${TALLOC_VERSION}.tar.gz"
PROOT_REPO="${PROOT_REPO:-https://github.com/termux/proot.git}"
PROOT_REF="${PROOT_REF:-master}"

if [[ -z "$NDK" || ! -d "$NDK" ]]; then
  echo "Error: ANDROID_NDK_HOME is not set or does not exist. Install Android NDK r27+." >&2
  exit 1
fi

# Prefer SDK CMake if available and not already on PATH
SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -n "$SDK_ROOT" && -d "$SDK_ROOT/cmake" ]]; then
  SDK_CMAKE_BIN="$(find "$SDK_ROOT/cmake" -maxdepth 2 -type d -name bin 2>/dev/null | sort -V | tail -n 1 || true)"
  if [[ -n "$SDK_CMAKE_BIN" ]]; then
    export PATH="$SDK_CMAKE_BIN:$PATH"
  fi
fi

for tool in cmake ninja git curl make tar pkg-config; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "Error: missing required host tool '$tool'." >&2
    exit 1
  fi
done

HOST_OS="$(uname -s | tr '[:upper:]' '[:lower:]')"
case "$HOST_OS" in
  linux)  HOST_TAG="linux-x86_64" ;;
  darwin) HOST_TAG="darwin-x86_64" ;;
  *)
    echo "Error: unsupported host OS '$HOST_OS'." >&2
    exit 1
    ;;
esac

TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG"
if [[ ! -d "$TOOLCHAIN/bin" ]]; then
  echo "Error: NDK LLVM toolchain not found at $TOOLCHAIN/bin" >&2
  exit 1
fi

WORK_DIR="$ROOT_DIR/build/native-src"
mkdir -p "$WORK_DIR" "$OUT_DIR"

# Fetch talloc source once
TALLOC_SRC="$WORK_DIR/talloc-${TALLOC_VERSION}"
if [[ ! -f "$TALLOC_SRC/talloc.c" ]]; then
  echo "==> Downloading talloc ${TALLOC_VERSION}..."
  curl -fsSL "$TALLOC_URL" -o "$WORK_DIR/talloc.tar.gz"
  tar -xzf "$WORK_DIR/talloc.tar.gz" -C "$WORK_DIR"
  rm -f "$WORK_DIR/talloc.tar.gz"
fi

# Fetch termux/proot source once
PROOT_SRC="$WORK_DIR/proot"
if [[ ! -d "$PROOT_SRC/src" ]]; then
  echo "==> Cloning ${PROOT_REPO} (${PROOT_REF})..."
  rm -rf "$PROOT_SRC"
  git clone --depth 1 --branch "$PROOT_REF" "$PROOT_REPO" "$PROOT_SRC"
fi

for ABI in "${ABIS[@]}"; do
  echo ""
  echo "=========================================="
  echo " Building native libraries for ${ABI}"
  echo "=========================================="

  case "$ABI" in
    arm64-v8a)
      TARGET="aarch64-linux-android"
      SIZEOF_VOID_P=8
      ;;
    x86_64)
      TARGET="x86_64-linux-android"
      SIZEOF_VOID_P=8
      ;;
    *)
      echo "Error: unsupported ABI '$ABI' (supported: arm64-v8a, x86_64)" >&2
      exit 1
      ;;
  esac

  ABI_OUT="$OUT_DIR/$ABI"
  mkdir -p "$ABI_OUT"

  CC="$TOOLCHAIN/bin/${TARGET}${API_LEVEL}-clang"
  AR="$TOOLCHAIN/bin/llvm-ar"
  RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
  OBJCOPY="$TOOLCHAIN/bin/llvm-objcopy"
  OBJDUMP="$TOOLCHAIN/bin/llvm-objdump"
  READELF="$TOOLCHAIN/bin/llvm-readelf"
  STRIP="$TOOLCHAIN/bin/llvm-strip"

  if [[ ! -x "$CC" ]]; then
    echo "Error: NDK compiler not found at $CC" >&2
    exit 1
  fi

  # 1. Build libtitanpty.so (CMake + Ninja, 16 KB aligned)
  echo "==> [1/3] Building libtitanpty.so (${ABI})..."
  PTY_BUILD="$ROOT_DIR/build/native-titanpty-${ABI}"
  rm -rf "$PTY_BUILD"
  cmake -S "$ROOT_DIR/app/src/main/cpp" -B "$PTY_BUILD" \
    -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM="android-${API_LEVEL}" \
    -DANDROID_STL=none \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384"
  cmake --build "$PTY_BUILD"
  cp "$PTY_BUILD/libtitanpty.so" "$ABI_OUT/libtitanpty.so"
  chmod 0755 "$ABI_OUT/libtitanpty.so"

  # 2. Build static libtalloc.a directly (no waf needed; do NOT copy lib/replace/replace.h)
  echo "==> [2/3] Building static libtalloc.a (${ABI})..."
  TALLOC_BUILD="$ROOT_DIR/build/native-talloc-${ABI}"
  rm -rf "$TALLOC_BUILD"
  mkdir -p "$TALLOC_BUILD/include" "$TALLOC_BUILD/lib/pkgconfig"
  cp "$TALLOC_SRC/talloc.h" "$TALLOC_BUILD/include/talloc.h"

  cat > "$TALLOC_BUILD/include/config.h" <<EOF
#ifndef TITAN_TALLOC_CONFIG_H
#define TITAN_TALLOC_CONFIG_H
#define _GNU_SOURCE 1
#define HAVE_LIBREPLACE 1
#define HAVE_SYS_TYPES_H 1
#define HAVE_SYS_STAT_H 1
#define HAVE_SYS_AUXV_H 1
#define HAVE_STDLIB_H 1
#define HAVE_STRING_H 1
#define HAVE_STRINGS_H 1
#define HAVE_INTTYPES_H 1
#define HAVE_STDINT_H 1
#define HAVE_UNISTD_H 1
#define HAVE_STDARG_H 1
#define HAVE_STDDEF_H 1
#define HAVE_STDIO_H 1
#define HAVE_ERRNO_H 1
#define HAVE_LIMITS_H 1
#define HAVE_DLFCN_H 1
#define HAVE_STDBOOL_H 1
#define HAVE_BOOL 1
#define HAVE_INTPTR_T 1
#define HAVE_UINTPTR_T 1
#define HAVE_PTRDIFF_T 1
#define HAVE_USECONDS_T 1
#define HAVE_STRERROR 1
#define HAVE_MEMSET 1
#define HAVE_MEMMOVE 1
#define HAVE_MEMCPY 1
#define HAVE_VSNPRINTF 1
#define HAVE_SNPRINTF 1
#define HAVE_STRNLEN 1
#define HAVE_STRDUP 1
#define HAVE_STRNDUP 1
#define HAVE_VA_COPY 1
#define HAVE_GETAUXVAL 1
#define HAVE_USLEEP 1
#define HAVE_VOLATILE 1
#define HAVE_FUNCTION_MACRO 1
#define HAVE_CONSTRUCTOR_ATTRIBUTE 1
#define HAVE_DESTRUCTOR_ATTRIBUTE 1
#define HAVE_VISIBILITY_ATTR 1
#define HAVE_ATTRIBUTE_PRINTF 1
#define TALLOC_BUILD_VERSION_MAJOR 2
#define TALLOC_BUILD_VERSION_MINOR 4
#define TALLOC_BUILD_VERSION_RELEASE 2
#define SIZEOF_VOID_P ${SIZEOF_VOID_P}
#define SIZEOF_SIZE_T ${SIZEOF_VOID_P}
#endif
EOF

  # Minimal bionic-native replace.h so talloc.c never triggers configure-time fallback typedefs
  cat > "$TALLOC_BUILD/include/replace.h" <<'EOF'
#ifndef TITAN_BIONIC_REPLACE_H
#define TITAN_BIONIC_REPLACE_H
#include "config.h"
#include <errno.h>
#include <inttypes.h>
#include <limits.h>
#include <stdarg.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

#ifndef _PUBLIC_
#define _PUBLIC_ __attribute__((visibility("default")))
#endif
#ifndef PRINTF_ATTRIBUTE
#define PRINTF_ATTRIBUTE(a1, a2) __attribute__((format(__printf__, a1, a2)))
#endif
#ifndef __location__
#define __STR(x) #x
#define __STR2(x) __STR(x)
#define __location__ __FILE__ ":" __STR2(__LINE__)
#endif
#ifndef MIN
#define MIN(a, b) ((a) < (b) ? (a) : (b))
#endif
#ifndef MAX
#define MAX(a, b) ((a) > (b) ? (a) : (b))
#endif
#ifndef likely
#define likely(x) __builtin_expect(!!(x), 1)
#endif
#ifndef unlikely
#define unlikely(x) __builtin_expect(!!(x), 0)
#endif
#ifndef discard_const_p
#define discard_const_p(type, ptr) ((type *)((intptr_t)(ptr)))
#endif
#endif
EOF

  "$CC" -D__STDC_WANT_LIB_EXT1__=1 -DHAVE_CONFIG_H \
    -DTALLOC_BUILD_VERSION_MAJOR=2 \
    -DTALLOC_BUILD_VERSION_MINOR=4 \
    -DTALLOC_BUILD_VERSION_RELEASE=2 \
    -fPIC -O2 \
    -I"$TALLOC_BUILD/include" -I"$TALLOC_SRC" \
    -c "$TALLOC_SRC/talloc.c" -o "$TALLOC_BUILD/talloc.o"
  "$AR" rcs "$TALLOC_BUILD/lib/libtalloc.a" "$TALLOC_BUILD/talloc.o"
  "$RANLIB" "$TALLOC_BUILD/lib/libtalloc.a"

  cat > "$TALLOC_BUILD/lib/pkgconfig/talloc.pc" <<EOF
prefix=${TALLOC_BUILD}
libdir=${TALLOC_BUILD}/lib
includedir=${TALLOC_BUILD}/include

Name: talloc
Description: A hierarchical pool based memory system with destructors
Version: ${TALLOC_VERSION}
Libs: -L${TALLOC_BUILD}/lib -ltalloc
Cflags: -I${TALLOC_BUILD}/include
EOF

  # 3. Build libproot.so + libproot-loader.so from termux/proot
  echo "==> [3/3] Building libproot.so & libproot-loader.so (${ABI})..."
  PROOT_WORK="$ROOT_DIR/build/native-proot-${ABI}"
  rm -rf "$PROOT_WORK"
  cp -a "$PROOT_SRC" "$PROOT_WORK"

  # Android NDK aarch64 clang does not support -m32; disable 32-bit loader target on arm64-v8a
  if [[ "$ABI" == "arm64-v8a" ]]; then
    sed -i '/HAS_LOADER_32BIT/d' "$PROOT_WORK/src/arch.h"
  fi

  # termux/proot extension/ashmem_memfd/ashmem_memfd.c calls strcmp() and memset()
  # without #include <string.h>, which NDK r27 Clang 18 rejects as hard errors.
  ASHMEM_C="$PROOT_WORK/src/extension/ashmem_memfd/ashmem_memfd.c"
  if [[ -f "$ASHMEM_C" ]] && ! grep -q '#include <string.h>' "$ASHMEM_C"; then
    sed -i '0,/#include <stdlib.h>/{s|#include <stdlib.h>|#include <stdlib.h>\n#include <string.h>|}' "$ASHMEM_C"
    echo "==> Patched missing #include <string.h> in ashmem_memfd.c"
  fi

  # loader/loader-info.awk uses GNU awk's strtonum(); verify awk supports it (install gawk on Ubuntu)
  if ! awk 'BEGIN { exit (strtonum("0x10") == 16 ? 0 : 1) }' >/dev/null 2>&1; then
    if command -v gawk >/dev/null 2>&1; then
      AWK_SHIM_DIR="$ROOT_DIR/build/awk-shim"
      mkdir -p "$AWK_SHIM_DIR"
      ln -sf "$(command -v gawk)" "$AWK_SHIM_DIR/awk"
      export PATH="$AWK_SHIM_DIR:$PATH"
      echo "==> Using gawk shim for loader-info.awk"
    else
      echo "Error: awk does not support strtonum() (install gawk for proot loader-info.awk)." >&2
      exit 1
    fi
  fi

  # Runtime supplies PROOT_LOADER via ProotCommandBuilder env; unbundle so SELinux/W^X allows exec from jniLibs.
  # Only libtalloc.a exists in $TALLOC_BUILD/lib so -ltalloc links talloc statically.
  # Link both proot and loader with -Wl,-z,max-page-size=16384 for Android 15+ 16 KB page-size support.
  PKG_CONFIG_PATH="$TALLOC_BUILD/lib/pkgconfig" \
  PKG_CONFIG_LIBDIR="$TALLOC_BUILD/lib/pkgconfig" \
  CFLAGS="-O2 -fPIC -I$TALLOC_BUILD/include -DARG_MAX=131072 -D_FILE_OFFSET_BITS=64 -Wno-error=implicit-function-declaration -Wno-error=int-conversion -Wno-error=incompatible-function-pointer-types -Wno-deprecated-declarations" \
  LDFLAGS="-L$TALLOC_BUILD/lib -Wl,-z,max-page-size=16384" \
  LOADER_LDFLAGS="-Wl,-z,max-page-size=16384" \
  make -C "$PROOT_WORK/src" -j"$(nproc)" \
    V=1 \
    CC="$CC" \
    LD="$CC" \
    AR="$AR" \
    OBJCOPY="$OBJCOPY" \
    OBJDUMP="$OBJDUMP" \
    STRIP="$STRIP" \
    PROOT_UNBUNDLE_LOADER="/system/bin/false" \
    proot loader/loader

  if [[ ! -f "$PROOT_WORK/src/proot" ]]; then
    echo "Error: proot binary was not produced at $PROOT_WORK/src/proot" >&2
    exit 1
  fi
  LOADER_SRC="$PROOT_WORK/src/loader/loader"
  if [[ ! -f "$LOADER_SRC" ]]; then
    LOADER_SRC="$(find "$PROOT_WORK/src" -type f -name 'loader' | head -n 1 || true)"
  fi
  if [[ -z "$LOADER_SRC" || ! -f "$LOADER_SRC" ]]; then
    echo "Error: proot loader binary was not produced under $PROOT_WORK/src" >&2
    exit 1
  fi

  cp "$PROOT_WORK/src/proot" "$ABI_OUT/libproot.so"
  cp "$LOADER_SRC" "$ABI_OUT/libproot-loader.so"
  chmod 0755 "$ABI_OUT/libproot.so" "$ABI_OUT/libproot-loader.so"

  # Strip symbols safely (skip loader so its custom freestanding layout stays untouched)
  "$STRIP" --strip-unneeded "$ABI_OUT/libtitanpty.so" || true
  "$STRIP" --strip-unneeded "$ABI_OUT/libproot.so" || true

  echo "==> Verifying static talloc linkage (must NOT list libtalloc.so in NEEDED):"
  "$READELF" -d "$ABI_OUT/libproot.so" | grep NEEDED || true
  if "$READELF" -d "$ABI_OUT/libproot.so" | grep -q 'libtalloc\.so'; then
    echo "Error: libproot.so dynamically depends on libtalloc.so instead of static libtalloc.a!" >&2
    exit 1
  fi

  echo "==> Verifying ELF outputs and LOAD segment alignment for ${ABI}:"
  for so in libtitanpty.so libproot.so libproot-loader.so; do
    path="$ABI_OUT/$so"
    if [[ ! -s "$path" ]]; then
      echo "Error: missing or empty $path" >&2
      exit 1
    fi
    ls -lh "$path"
    "$READELF" -l "$path" | grep -E "LOAD|0x4000|0x10000" | head -n 6 || true
  done
done

CHECKSUM_FILE="$ROOT_DIR/build/native-sha256sums.txt"
mkdir -p "$(dirname "$CHECKSUM_FILE")"
(cd "$OUT_DIR" && find "${ABIS[@]}" -type f -name '*.so' -print0 | sort -z | xargs -0 sha256sum > "$CHECKSUM_FILE")
echo ""
echo "Native artifacts ready in: $OUT_DIR"
cat "$CHECKSUM_FILE"
