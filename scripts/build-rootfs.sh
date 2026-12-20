#!/usr/bin/env bash
# Builds a reproducible Debian 13 (trixie) arm64 rootfs tarball for TitanCode v0.2.0.
# Requires a Linux host (or GitHub Actions runner) with: debootstrap, qemu-aarch64-static, xz-utils, curl.
set -euo pipefail

OUT_DIR="${1:-artifacts/rootfs}"
ROOTFS_WORK="build/rootfs-trixie-arm64"
TAR_NAME="debian-trixie-arm64-v0.2.0.tar.xz"
MIRROR="${DEBIAN_MIRROR:-http://deb.debian.org/debian}"

for tool in debootstrap qemu-aarch64-static xz tar; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "Error: missing required tool '$tool'. Run this script on Debian/Ubuntu or via .github/workflows/build.yml." >&2
    exit 1
  fi
done

rm -rf "$ROOTFS_WORK"
mkdir -p "$ROOTFS_WORK" "$OUT_DIR"

echo "Bootstrapping Debian 13 (trixie) arm64..."
sudo debootstrap --arch=arm64 --foreign --variant=minbase trixie "$ROOTFS_WORK" "$MIRROR"
sudo cp "$(command -v qemu-aarch64-static)" "$ROOTFS_WORK/usr/bin/"
sudo chroot "$ROOTFS_WORK" /debootstrap/debootstrap --second-stage

echo "Installing core toolchain (bash, coreutils, git, curl, python3, nodejs, npm, openssh-client, ca-certificates)..."
sudo chroot "$ROOTFS_WORK" apt-get update
sudo chroot "$ROOTFS_WORK" env DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
  bash coreutils findutils grep sed gawk tar gzip xz-utils unzip zip \
  ca-certificates curl wget git openssh-client nano less iputils-ping dnsutils \
  python3 python3-pip python3-venv nodejs npm

echo "Installing TitanCode CLI & catalog..."
sudo mkdir -p "$ROOTFS_WORK/usr/local/bin" "$ROOTFS_WORK/usr/local/share/titan"
sudo cp app/src/main/assets/titan/titan.sh "$ROOTFS_WORK/usr/local/bin/titan"
sudo chmod +x "$ROOTFS_WORK/usr/local/bin/titan"
sudo cp app/src/main/assets/titan/catalog.json "$ROOTFS_WORK/usr/local/share/titan/catalog.json"
sudo cp app/src/main/assets/titan/device-selftest.sh "$ROOTFS_WORK/usr/local/share/titan/device-selftest.sh"

echo "Cleaning apt cache and creating $OUT_DIR/$TAR_NAME..."
sudo chroot "$ROOTFS_WORK" apt-get clean
sudo rm -rf "$ROOTFS_WORK/var/lib/apt/lists/"* "$ROOTFS_WORK/usr/bin/qemu-aarch64-static"

sudo tar -C "$ROOTFS_WORK" --numeric-owner -cJf "$OUT_DIR/$TAR_NAME" .
(cd "$OUT_DIR" && sha256sum "$TAR_NAME" > "${TAR_NAME}.sha256")
echo "Rootfs ready: $OUT_DIR/$TAR_NAME"
ls -lh "$OUT_DIR/$TAR_NAME"
