# TitanCode v0.2.0 — Linux Runtime Guide

TitanCode executes user code inside a real unprivileged **Debian 13 (`trixie`, `arm64-v8a`)** rootfs launched through `proot` and a native C/JNI PTY (`libtitanpty.so`).

## What Is NOT Bundled in the AI Studio Container APK

The AI Studio cloud build environment does **not** include Android NDK, CMake, `debootstrap`, `qemu-aarch64-static`, `xz`, `zstd`, or `git-lfs`. Consequently, `apk/TitanCode-v0.2.0.apk` built inside AI Studio ships without:
- `app/src/main/jniLibs/arm64-v8a/libtitanpty.so`
- `app/src/main/jniLibs/arm64-v8a/libproot.so`
- `app/src/main/jniLibs/arm64-v8a/libproot-loader.so`
- `app/src/main/assets/rootfs/debian-trixie-arm64.tar.xz` (+ `.sha256`)

When these artifacts are absent, TitanCode reports **Missing Runtime Artifacts** honestly in Onboarding and Runtime Doctor.

## Building Native Binaries (`scripts/build-native.sh`)

Prerequisites on a Linux host (or GitHub Actions `ubuntu-latest`):
- Android NDK r27+ (`ANDROID_NDK_HOME`)
- CMake 3.22+ and Ninja

```bash
bash scripts/build-native.sh
```

What it builds/verifies:
- `libtitanpty.so` from `app/src/main/cpp/titanpty.c` (compiled with 16 KB ELF page-size alignment: `-Wl,-z,max-page-size=16384`).
- `libproot.so` and `libproot-loader.so` (from PRoot GPL-2.0 source pinned in the script).
- Outputs into `artifacts/native/arm64-v8a/` (and `x86_64` for emulator testing when enabled).

## Building the Debian 13 Rootfs (`scripts/build-rootfs.sh`)

Prerequisites on a Linux host with root/sudo (or GitHub Actions):
- `debootstrap`, `qemu-user-static`, `xz-utils`

```bash
sudo bash scripts/build-rootfs.sh
```

Produces:
- `artifacts/rootfs/debian-trixie-arm64.tar.xz`
- `artifacts/rootfs/debian-trixie-arm64.tar.xz.sha256`

Contents:
- Minimal Debian 13 (`trixie`) `arm64` base system
- `bash`, `coreutils`, `curl`, `ca-certificates`, `git`, `openssh-client`, `jq`, `ripgrep`, `less`, `procps`, `nano`
- PowerShell 7 (`pwsh`) when available for `arm64` (gracefully falls back to Bash with diagnostic note if unavailable)
- Bundled `/usr/local/bin/titan` CLI (`app/src/main/assets/titan/titan.sh`) and `/usr/local/share/titan/catalog.json`

## Building a Full APK with Artifacts

```bash
bash scripts/build-apk.sh --artifacts artifacts/
```

This copies `artifacts/native/` → `app/src/main/jniLibs/` and `artifacts/rootfs/` → `app/src/main/assets/rootfs/`, runs `./gradlew assembleDebug`, verifies SHA-256, and writes `apk/TitanCode-v0.2.0.apk` without overwriting earlier APKs (`v0.1.0`–`v0.1.3`).

GitHub Actions workflow `.github/workflows/build.yml` automates all three stages (`build-native` → `build-rootfs` → `build-apk`).

## Runtime Details

### 16 KB Page Size Compatibility
Android 15+ devices can boot with 16 KB memory pages. `app/src/main/cpp/CMakeLists.txt` sets `-Wl,-z,max-page-size=16384` so `libtitanpty.so` passes Android 15/16 ELF alignment checks. Doctor displays the live page size reported by `Os.sysconf(OsConstants._SC_PAGESIZE)`.

### `PROOT_NO_SECCOMP` Fallback
Some vendor kernels restrict seccomp filter tracing inside `proot`. If a session fails to boot with seccomp errors, Doctor offers a toggle/metadata flag to relaunch with `PROOT_NO_SECCOMP=1`.

### DNS Configuration
`SystemFilesGenerator.buildResolvConf()` populates `/etc/resolv.conf` exclusively from Android's active `LinkProperties.dnsServers`. It never hardcodes `8.8.8.8` or `1.1.1.1`. When offline or no DNS servers are reported, Doctor displays a clear warning.

### Android Phantom Process Killer (SDK-Aware)
Android 12–14+ caps background child processes per app at 32 (`max_phantom_processes`):
- **Android 11 (API 30) and lower**: Not affected.
- **Android 12–13 (API 31–33)**: Copyable ADB command:
  ```bash
  adb shell device_config put activity_manager max_phantom_processes 2147483647
  adb shell settings put global settings_enable_monitor_phantom_procs false
  ```
- **Android 14+ (API 34+)**: Go to **Developer options → Disable child process restrictions** (no ADB needed).

### Optional Local Sideload Manifest Overlay (Non-Play Builds)
This project maintains a single build flavor (no `productFlavors`) and Play-compliant permissions only. If you maintain a private sideload fork that needs `MANAGE_EXTERNAL_STORAGE`, add it only in a local manifest overlay:
```xml
<!-- local-sideload/AndroidManifest.xml (NOT included in Play/default build) -->
<uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE" />
```

## The `titan` CLI & `.titanpack` Offline Packs

Inside the Linux terminal:
- `titan lang list` — list all 20 packages from bundled `catalog.json`
- `titan lang install <id>` — install via `apt-get` / package manager using configured mirror
- `titan lang remove <id>` — remove installed package
- `titan lang use <id> <version>` — select active version
- `titan doctor` — inspect runtime health, ABI, page size, DNS, and `pwsh`
- `titan mirror get|set <url>` — inspect or update apt mirror URL
- `titan pack export <id>` / `titan pack import <file.titanpack>` — offline SHA-256-verified archive transfer
- `titan input-test` — print raw hex codes for verifying IME keys, `Backspace`, `Ctrl`, `Alt`, and arrows

## On-Device Verification

Run on a real ARM64 Android phone after installing a full CI-built APK:
```bash
bash scripts/device-selftest.sh
```
(Also bundled inside the app at `/usr/local/share/titan/device-selftest.sh`.)
