#!/usr/bin/env bash
# Builds a reproducible Debian 13 (trixie) arm64 rootfs tarball for TitanCode.
# Output defaults to app/src/main/assets/rootfs/debian-trixie-arm64.tar.xz (+ .sha256).
# Requires a Linux host (or ubuntu-24.04 GitHub runner) with:
#   debootstrap, qemu-user-static, binfmt-support, xz-utils, curl, tar.
# Usage: sudo bash scripts/build-rootfs.sh [OUT_DIR]
set -euxo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_DIR="${1:-$ROOT_DIR/app/src/main/assets/rootfs}"
ROOTFS_WORK="$ROOT_DIR/build/rootfs-trixie-arm64"
TAR_NAME="debian-trixie-arm64.tar.xz"
MIRROR="${DEBIAN_MIRROR:-http://deb.debian.org/debian}"
INSTALL_PWSH="${INSTALL_POWERSHELL:-1}"

if [[ "$(id -u)" -ne 0 ]]; then
  SUDO="sudo"
else
  SUDO=""
fi

for tool in debootstrap qemu-aarch64-static xz tar curl; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "Error: missing required tool '$tool'. Install: debootstrap qemu-user-static binfmt-support xz-utils curl" >&2
    exit 1
  fi
done

# Ensure qemu-aarch64 binfmt handler is registered on clean runners
if command -v update-binfmts >/dev/null 2>&1; then
  $SUDO update-binfmts --enable qemu-aarch64 || true
fi

MOUNTED_DIRS=()
cleanup() {
  local rc=$?
  set +e
  for m in "${MOUNTED_DIRS[@]}"; do
    $SUDO umount -lf "$m" 2>/dev/null || true
  done
  $SUDO rm -f "$ROOTFS_WORK/etc/resolv.conf" 2>/dev/null || true
  exit "$rc"
}
trap cleanup EXIT

$SUDO rm -rf "$ROOTFS_WORK"
mkdir -p "$ROOTFS_WORK" "$OUT_DIR"

echo "==> [1/5] Bootstrapping Debian 13 (trixie) arm64 (first stage)..."
$SUDO debootstrap --arch=arm64 --foreign --variant=minbase trixie "$ROOTFS_WORK" "$MIRROR"
$SUDO cp "$(command -v qemu-aarch64-static)" "$ROOTFS_WORK/usr/bin/"
$SUDO chmod 0755 "$ROOTFS_WORK/usr/bin/qemu-aarch64-static"

echo "==> [2/5] Running debootstrap second stage via qemu-aarch64..."
$SUDO chroot "$ROOTFS_WORK" /debootstrap/debootstrap --second-stage

# Bind host pseudo-filesystems and DNS for reliable apt & curl inside chroot
for fs in dev dev/pts proc sys; do
  $SUDO mkdir -p "$ROOTFS_WORK/$fs"
  $SUDO mount --bind "/$fs" "$ROOTFS_WORK/$fs"
  MOUNTED_DIRS=("$ROOTFS_WORK/$fs" ${MOUNTED_DIRS[@]+"${MOUNTED_DIRS[@]}"})
done
if [[ -f /etc/resolv.conf ]]; then
  $SUDO cp -L /etc/resolv.conf "$ROOTFS_WORK/etc/resolv.conf"
fi

echo "==> [3/5] Installing core toolchain (nodejs, npm, python3, pip, git, curl, build-essential)..."
$SUDO chroot "$ROOTFS_WORK" /bin/bash -euxc "
  export DEBIAN_FRONTEND=noninteractive
  apt-get update
  apt-get install -y --no-install-recommends \
    bash coreutils findutils grep sed gawk tar gzip xz-utils unzip zip \
    ca-certificates curl wget git openssh-client nano less iputils-ping dnsutils \
    build-essential python3 python3-pip python3-venv nodejs npm
"

# Optional PowerShell 7 (arm64 tarball from GitHub Releases; non-fatal if unavailable)
if [[ "$INSTALL_PWSH" == "1" ]]; then
  echo "==> [3b/5] Attempting PowerShell 7 (linux-arm64) install..."
  PWSH_URL="$(curl -fsSL https://api.github.com/repos/PowerShell/PowerShell/releases/latest 2>/dev/null \
    | grep -oE 'https://github.com/PowerShell/PowerShell/releases/download/[^"]+linux-arm64\.tar\.gz' \
    | head -n 1 || true)"
  if [[ -n "$PWSH_URL" ]]; then
    echo "    Found PowerShell arm64 archive: $PWSH_URL"
    if $SUDO chroot "$ROOTFS_WORK" /bin/bash -s -- "$PWSH_URL" <<'EOF'; then
      set -euxo pipefail
      export DEBIAN_FRONTEND=noninteractive
      PWSH_URL="$1"
      apt-get update
      ICU_PKG="$(apt-cache search '^libicu[0-9]+$' | awk '{print $1}' | sort -V | tail -n 1 || true)"
      apt-get install -y --no-install-recommends libgcc-s1 libssl3t64 zlib1g libstdc++6 ${ICU_PKG:+"$ICU_PKG"} \
        || apt-get install -y --no-install-recommends libgcc-s1 libssl3 zlib1g libstdc++6 ${ICU_PKG:+"$ICU_PKG"} \
        || true
      curl -fsSL "$PWSH_URL" -o /tmp/powershell.tar.gz
      mkdir -p /opt/microsoft/powershell/7
      tar -xzf /tmp/powershell.tar.gz -C /opt/microsoft/powershell/7
      chmod +x /opt/microsoft/powershell/7/pwsh
      ln -sf /opt/microsoft/powershell/7/pwsh /usr/bin/pwsh
      rm -f /tmp/powershell.tar.gz
EOF
      echo "    PowerShell 7 installed successfully."
    else
      echo "    Warning: PowerShell 7 installation failed; continuing with Bash profile."
      $SUDO rm -rf "$ROOTFS_WORK/opt/microsoft/powershell/7" "$ROOTFS_WORK/usr/bin/pwsh" "$ROOTFS_WORK/tmp/powershell.tar.gz"
    fi
  else
    echo "    Warning: Could not resolve latest PowerShell arm64 tarball URL; skipping pwsh."
  fi
fi

echo "==> [4/5] Installing TitanCode CLI, catalog & self-test..."
$SUDO mkdir -p "$ROOTFS_WORK/usr/local/bin" "$ROOTFS_WORK/usr/local/share/titan"
$SUDO cp "$ROOT_DIR/app/src/main/assets/titan/titan.sh" "$ROOTFS_WORK/usr/local/bin/titan"
$SUDO chmod 0755 "$ROOTFS_WORK/usr/local/bin/titan"
$SUDO cp "$ROOT_DIR/app/src/main/assets/titan/catalog.json" "$ROOTFS_WORK/usr/local/share/titan/catalog.json"
$SUDO cp "$ROOT_DIR/app/src/main/assets/titan/device-selftest.sh" "$ROOTFS_WORK/usr/local/share/titan/device-selftest.sh"
$SUDO chmod 0755 "$ROOTFS_WORK/usr/local/share/titan/device-selftest.sh"

# Clean apt caches & unmount pseudo-filesystems before archiving
$SUDO chroot "$ROOTFS_WORK" apt-get clean
$SUDO rm -rf "$ROOTFS_WORK/var/lib/apt/lists/"* "$ROOTFS_WORK/tmp/"* "$ROOTFS_WORK/usr/bin/qemu-aarch64-static"

for m in "${MOUNTED_DIRS[@]}"; do
  $SUDO umount -lf "$m" 2>/dev/null || true
done
MOUNTED_DIRS=()
$SUDO rm -f "$ROOTFS_WORK/etc/resolv.conf"

echo "==> [5/5] Compressing $OUT_DIR/$TAR_NAME..."
# Use all CPU cores for XZ compression at balanced preset (-6)
XZ_OPT="-T0 -6" $SUDO tar -C "$ROOTFS_WORK" --numeric-owner -cJf "$OUT_DIR/$TAR_NAME" .
(cd "$OUT_DIR" && $SUDO sha256sum "$TAR_NAME" > "${TAR_NAME}.sha256")

if [[ -n "${SUDO_USER:-}" ]]; then
  $SUDO chown "$SUDO_USER":"$(id -gn "$SUDO_USER")" "$OUT_DIR/$TAR_NAME" "$OUT_DIR/${TAR_NAME}.sha256"
fi

echo "Rootfs ready: $OUT_DIR/$TAR_NAME"
ls -lh "$OUT_DIR/$TAR_NAME" "$OUT_DIR/${TAR_NAME}.sha256"
