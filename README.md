# TitanCode (v0.2.5)

VS Code–inspired mobile code editor for Android built with **Kotlin, Jetpack Compose, and Material 3**, architected around a **single real Linux terminal** powered by a native C/JNI PTY (`libtitanpty.so`) and unprivileged `proot` + Debian 13 (`trixie`, `arm64-v8a`) with PowerShell 7 (`pwsh`) and Bash profiles.

> **Important Build Note:** The APK built inside the AI Studio cloud container (`apk/TitanCode-v0.2.0.apk`) does **not** bundle `libproot.so`, `libproot-loader.so`, `libtitanpty.so`, or the Debian rootfs archive because NDK, CMake, `debootstrap`, and `qemu-aarch64-static` are unavailable in this environment. When launched without those artifacts, Onboarding and Runtime Doctor honestly report **Missing Runtime Artifacts** with exact build instructions.

## Features (v0.2.0)
- **Single Real Terminal (PTY + PRoot)**: Native ANSI VT/256/24-bit color terminal backed by `openpty()`/`fork`/`exec`, `SessionManager` (up to 8 live sessions, 2 MB ring buffer, credit-based flow control), foreground `TerminalService`, and PowerShell 7 / Bash profiles.
- **Inline Terminal Input (`TitanInput`)**: Direct typing with U+200B phantom sentinel for Backspace, 50 ms IME deduplication, sticky `Ctrl`/`Alt`/`Shift` modifiers, bracketed paste, and an optional Compose input bar (OFF by default).
- **Themes**: Campbell (default), Windows PowerShell, Classic PowerShell, Dark+, Light, plus Windows Terminal JSON theme import.
- **Bundled Language Manager & `titan` CLI**: Offline catalog (`app/src/main/assets/titan/catalog.json`, 20 Debian 13 packages), `/usr/local/bin/titan` CLI, and SHA-256-verified `.titanpack` offline import/export.
- **Desktop Home, SAF & Linked Overlays**: Project manager with search, Grid/List toggle, sorting, soft-delete undo, ZIP import/export, SAF folder import/export, linked-folder ext4 overlays (`node_modules`, `.venv`, `target`, `build`, `dist`, `.cache`), and `TitanDocumentsProvider`.
- **File Explorer & Editor**: Syntax highlighting, rainbow brackets, folding, indent guides, minimap, find/replace (regex), filename-first icon badges, `.env` masking, inline File Outline symbols, and case-insensitive sibling collision warnings.
- **Onboarding & Runtime Doctor**: 5-step skippable onboarding, SDK-aware Android 11/12/13/14+ phantom-process killer guide, live page-size & DNS diagnostics, redacted report copy, Repair, and typed `"RESET"` confirmation.

## Building Native Binaries, Rootfs & Full APK

On a Linux machine with Android NDK r27+, CMake 3.22+, `debootstrap`, `qemu-user-static`, and `xz-utils` (or via `.github/workflows/build.yml`):

```bash
# 1. Build libtitanpty.so + libproot.so + libproot-loader.so (arm64-v8a, 16 KB aligned)
bash scripts/build-native.sh app/src/main/jniLibs

# 2. Build Debian 13 (trixie) arm64 rootfs tarball + SHA-256
sudo bash scripts/build-rootfs.sh app/src/main/assets/rootfs

# 3. Assemble APK bundling native libs + rootfs
bash scripts/build-apk.sh
```

> **100 MB APK Size Rule:** Full runtime APKs containing the Debian 13 rootfs and native libraries can exceed GitHub's **100 MB** per-file git limit. Do **not** commit full APKs to git — publish them via **GitHub Actions workflow artifacts** and **GitHub Releases** (automated by `.github/workflows/build.yml` on `workflow_dispatch` and `v*` tags).

For an APK without bundled runtime artifacts (UI/tests only):
```bash
bash scripts/build-apk.sh
```
Old APKs (`apk/TitanCode-v0.1.0.apk` through `v0.2.0`) are preserved and never overwritten.

## Diagnostics & On-Device Self-Test
- Inside the app: open **Runtime Doctor** from the workbench or Onboarding.
- Inside the Linux terminal: run `titan doctor` or `titan input-test`.
- On a physical ARM64 Android device with a full CI build: `bash scripts/device-selftest.sh`.

## Documentation
- `docs/ARCHITECTURE.md` — System design & native Compose architecture
- `docs/RUNTIME.md` — Rootfs, native builds, 16 KB pages, seccomp & phantom-process guide
- `docs/design-system.md` — Color schemes, typography, spacing & accessibility
- `THIRD-PARTY-NOTICES.md` — Open-source licenses (including PRoot GPL-2.0)
- `CHECKLIST.md` — Requirements, section checklist, T01–T62 & deviations
- `TEST-REPORT.md` — Honest test execution report

## Bump Version
```bash
node scripts/bump-version.mjs --minor   # or --major, or 0.2.1
```
