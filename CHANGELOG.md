# Changelog

## v0.2.5 (2026-12-21)
### Fixed
- **Automatic first-launch rootfs install & visible progress overlay (`WorkbenchViewModel.kt`, `MainActivity.kt`, `OnboardingAndDoctorScreens.kt`):** On launch (including upgrades where `onboardingCompleted` is already `true`), if the Debian 13 rootfs is not yet installed and a bundled archive is detected in `assets/rootfs/`, TitanCode automatically begins extracting it and displays `RuntimeInstallOverlay` with live progress bar, MB count, ETA, current file, recent log lines, `Details & Logs`, and `Cancel`.
- **`RuntimeInstaller.kt` (silent errors, split-part assets, logging, merged-`/usr` symlinks):**
  - Streams bundled archives via `assets.open()` with live copy/join progress and probes `openFd()` strictly for diagnostic size logging.
  - Supports joining split parts (`*.part-aa`, `part-ab`, ...) sequentially into a single archive at install time in addition to single `.tar.xz`/`.tar.gz`/`.tar` archives.
  - Writes timestamped step-by-step logs to `filesDir/logs/runtime-install.log` (live `installLogs` StateFlow + full `readInstallLogText()`), persists `last_install_error.txt` on any `Throwable` instead of swallowing exceptions, and guards against concurrent duplicate installs.
  - Switched `resolveSafeTarTarget()` and `validateSymlinkTarget()` to lexical `java.nio.file.Path.normalize()` so Debian 13 merged-`/usr` absolute symlinks (e.g., `bin -> /usr/bin`) never falsely resolve against the Android host filesystem and throw `SecurityException`. Also fixed root dotfile handling (`entry.name.removePrefix("./")`).
- **Runtime Doctor (`RuntimeCore.kt`, `OnboardingAndDoctorScreens.kt`):** Shows exact bundled asset info, real `lastInstallError` text (never just `"Not installed"`), an **`Install runtime now`** button with live progress/cancel, a scrollable monospace live **Install log** console, and a **`Copy log`** button. Fixed `repairRuntime()` to report real failure reasons instead of `"Runtime repair finished"`.
- **Asset packaging & CI verification (`app/build.gradle.kts`, `scripts/build-apk.sh`, `.github/workflows/build.yml`):** Added `androidResources { noCompress += listOf("xz", "gz", "tar", "part-aa".."part-aj") }`. Both `build-apk.sh` and CI now verify rootfs staging before Gradle, print `unzip -l` / `unzip -lv | grep rootfs`, and fail the build if the rootfs asset is missing or recompressed.

### Changed
- Bumped version from `v0.2.4` (`versionCode = 9`) to `v0.2.5` (`versionCode = 10`).

## v0.2.4 (2026-12-21)
### Fixed
- **`scripts/build-native.sh` (`termux/proot` `ashmem_memfd.c` on NDK r27 Clang 18):** Patched missing `#include <string.h>` into `$PROOT_WORK/src/extension/ashmem_memfd/ashmem_memfd.c` before compiling (fixes both Clang 18 hard errors for undeclared `strcmp` and `memset`). Audited all 67 `termux/proot/src/*.c` files — `ashmem_memfd.c` was the only file missing `<string.h>`.
- **`scripts/build-native.sh` (Clang 18 legacy flags & `gawk` check):** Added `-Wno-error=implicit-function-declaration -Wno-error=int-conversion -Wno-error=incompatible-function-pointer-types -Wno-deprecated-declarations` to `CFLAGS`, and verified `awk` supports `strtonum()` (with automatic `gawk` shim fallback) for `loader/loader-info.awk` (`HAS_POKEDATA_WORKAROUND`).
- **`.github/workflows/build.yml`:** Added `gawk` to `build-native` apt packages so `loader/loader-info.awk` computes `offset_to_pokedata_workaround` accurately on `ubuntu-24.04` (where default `awk` is `mawk`).

### Changed
- Bumped version from `v0.2.3` (`versionCode = 8`) to `v0.2.4` (`versionCode = 9`). `libtitanpty.so` and UI untouched.

## v0.2.3 (2026-12-21)
### Fixed
- **`scripts/build-native.sh` (`libtalloc.a` on Android NDK r27 bionic/arm64):** Stopped copying `talloc-2.4.2/lib/replace/replace.h` directly. Wrote a complete bionic/arm64 `config.h` (`_GNU_SOURCE`, `HAVE_LIBREPLACE=1`, `HAVE_STDBOOL_H`, `HAVE_BOOL`, `HAVE_INTPTR_T`, `HAVE_UINTPTR_T`, `HAVE_PTRDIFF_T`, `HAVE_USECONDS_T`, `HAVE_SYS_AUXV_H`, `HAVE_GETAUXVAL`, `HAVE_MEMSET`, etc.) plus a minimal bionic-native `replace.h` defining only the macros `talloc.c` actually uses (`_PUBLIC_`, `PRINTF_ATTRIBUTE`, `__location__`, `MIN`, `MAX`, `likely`, `unlikely`, `discard_const_p`). Compiled with `-D__STDC_WANT_LIB_EXT1__=1 -DHAVE_CONFIG_H -DTALLOC_BUILD_VERSION_MAJOR=2 -DTALLOC_BUILD_VERSION_MINOR=4 -DTALLOC_BUILD_VERSION_RELEASE=2 -fPIC -O2`.
- **`scripts/build-native.sh` (`libproot.so` & `libproot-loader.so` on `arm64-v8a`):** Disabled `HAS_LOADER_32BIT` in the copied `arch.h` on `arm64-v8a` (prevents `aarch64-linux-android24-clang -m32` failure), passed `LOADER_LDFLAGS="-Wl,-z,max-page-size=16384"` alongside `LDFLAGS`, verified `libtalloc.so` is absent from `readelf -d` `NEEDED` entries (confirming static `libtalloc.a` linkage), and kept `set -euxo pipefail` enabled.
- **`.github/workflows/build.yml`:** Added `binutils` (`readelf`) to `build-native` apt packages for `proot`'s `HAS_POKEDATA_WORKAROUND` rule.

### Changed
- Bumped version from `v0.2.2` (`versionCode = 7`) to `v0.2.3` (`versionCode = 8`). `libtitanpty.so` and UI untouched.

## v0.2.2 (2026-12-21)
### Fixed
- **Removed `android-actions/setup-android@v3` from `.github/workflows/build.yml`:** Fixed `"Warning: Failed to find package 'tools'"` by using the preinstalled Android SDK on `ubuntu-24.04` (`/usr/local/lib/android/sdk` / `$ANDROID_HOME`), locating `sdkmanager` (with `find` fallback), accepting licenses, installing `"platform-tools"`, `"platforms;android-35"`, `"build-tools;35.0.0"`, and `"ndk;27.2.12479018"`, and exporting `ANDROID_NDK_HOME` via `$GITHUB_ENV`. Never installs the deprecated `"tools"` package.
- **Ubuntu 24.04 `apt-get` & Debian 13 (`trixie`) reliability:** Added `sudo apt-get update` immediately before every `apt-get install -y --no-install-recommends` with `DEBIAN_FRONTEND=noninteractive`, verified Ubuntu 24.04 package names (`debootstrap`, `qemu-user-static`, `binfmt-support`, `xz-utils`, `cmake`, `ninja-build`, `pkg-config`, `make`, `git`, `curl`, `tar`, `ca-certificates`, `file`), and updated Debian 13 PowerShell dependency install in `scripts/build-rootfs.sh` to try `libssl3t64` first (with `libssl3` fallback).
- **Verbose error logging & artifact integrity:** Enabled `set -euxo pipefail` across `scripts/build-native.sh`, `scripts/build-rootfs.sh`, and `scripts/build-apk.sh`, ensured `chmod +x scripts/*.sh gradlew`, split CI into `build-native`, `build-rootfs`, and `build-apk` using `actions/checkout@v4`, `actions/setup-java@v4`, `actions/upload-artifact@v4`, and `actions/download-artifact@v4`, and tarred `arm64-v8a/` native outputs to preserve execute bits across artifact transfer.

### Changed
- Bumped version from `v0.2.1` (`versionCode = 6`) to `v0.2.2` (`versionCode = 7`). No UI changes.

## v0.2.1 (2026-12-21)
### Fixed
- **GitHub Actions Full Runtime Pipeline (`.github/workflows/build.yml`):** Switched to `ubuntu-24.04`, triggered on `workflow_dispatch` and `v*` tags only, installed JDK 17, Android SDK, NDK r27 (`27.2.12479018`), CMake `3.22.1`, `debootstrap`, `qemu-user-static`, `binfmt-support`, `xz-utils`, `ninja-build`, and `pkg-config`. Automatically generates `debug.keystore` if absent on a clean runner, verifies all three `.so` files and `debian-trixie-arm64.tar.xz` inside the built APK via `unzip -l`, uploads only the versioned APK + `.sha256` as a workflow artifact, and attaches them to a GitHub Release on `v*` tags (`permissions: contents: write`).
- **`scripts/build-native.sh`:** Implemented actual cross-compilation of static `libtalloc.a` (with `talloc.pc`), `libproot.so`, and `libproot-loader.so` (from `termux/proot`, GPL-2.0) alongside `libtitanpty.so` for `arm64-v8a` with `-Wl,-z,max-page-size=16384` (16 KB page alignment), outputting directly to `app/src/main/jniLibs/arm64-v8a/` and writing checksums to `build/native-sha256sums.txt` (outside `jniLibs/`).
- **`scripts/build-rootfs.sh`:** Fixed output path/name to `app/src/main/assets/rootfs/debian-trixie-arm64.tar.xz`, added `update-binfmts --enable qemu-aarch64`, safe bind-mount `trap` cleanup, host `/etc/resolv.conf` copy during chroot, `build-essential` alongside `nodejs`/`npm`/`python3`/`python3-pip`/`git`/`curl`, best-effort PowerShell 7 `linux-arm64` tarball install with properly escaped chroot `libicu` lookup, multi-core `xz -T0 -6`, and `SUDO_USER` ownership fix.
- **`scripts/build-apk.sh`:** Added bundled artifact status reporting, clean-runner `debug.keystore` fallback, `.sha256` sidecar generation, `--force` flag for CI re-runs, and a >100 MB warning instructing not to commit oversized APKs to git.

### Changed
- Bumped version from `v0.2.0` (`versionCode = 5`) to `v0.2.1` (`versionCode = 6`). No UI changes.
- Updated `README.md` with the >100 MB APK publishing note (publish via GitHub Release / workflow artifact only).

## v0.2.0 (2026-12-20) — Real Terminal Rebuild
### Added
- **Real PTY + PRoot Architecture:** Native C/JNI PTY (`app/src/main/cpp/titanpty.c`, `CMakeLists.txt` with 16 KB ELF page-size alignment), `TitanPtyNative.kt`, `FakePty.kt`, `ProotCommandBuilder.kt`, `SystemFilesGenerator.kt`, `TerminalService.kt` (foreground service), and `SessionManager.kt` (up to 8 live sessions, 2 MB `ByteRingBuffer`, `PtyFlowController` 64 KB / 1 MB credit backpressure).
- **Atomic Rootfs Installer (`RuntimeInstaller.kt`):** Streaming TAR/XZ/GZ extraction via Apache Commons Compress + Tukaani XZ, SHA-256 verification, >= 2.5x free-space guard, path-traversal and symlink-escape rejection, resumable checkpoints, and `installFromBundledAsset()`.
- **Single Real Terminal & `TitanInput` (`terminal/`):** `TitanInput.kt` (U+200B phantom sentinel for Backspace, 50 ms dedup, sticky Ctrl/Alt/Shift, bracketed paste), `TerminalThemes.kt` (Campbell, Windows PowerShell, Classic PowerShell, Dark+, Light + Windows Terminal JSON import), `RunCommandMapper.kt` (file-extension mapping & clickable localhost/path:line links), `AnsiTerminalBuffer.kt`, and `TerminalPanelView.kt` (optional Compose bar OFF by default, Jump-to-bottom chip).
- **Offline Language Manager & `titan` CLI:** Bundled `app/src/main/assets/titan/catalog.json` (20 Debian 13 `trixie` packages), `titan.sh` (`lang`, `doctor`, `mirror`, `pack`, `input-test`), and `.titanpack` SHA-256-verified export/import round-trip (`LanguagePackManager.kt`).
- **SAF Folders, Linked Overlays & `TitanDocumentsProvider`:** `SafStorageHelper.kt` (skip-list, optional `.git`, traversal checks), `ProjectRepository` overlay directories (`node_modules`, `.venv`, `target`, `build`, `dist`, `.cache`) and soft-delete undo, `TitanDocumentsProvider.kt` exposing project folders to the system Files app, and Explorer case-insensitive sibling collision warnings (`⚠️` + Fix name).
- **Onboarding & Runtime Doctor (`OnboardingAndDoctorScreens.kt`):** 5-step skippable Onboarding with honest `MissingArtifacts` card, `POST_NOTIFICATIONS` & battery guidance, SDK-aware Android 11/12/13/14+ phantom-process killer guide, redacted diagnostics copy, Repair, typed `"RESET"` confirmation, and licenses view.
- **Build & Self-Test Automation:** `scripts/build-native.sh`, `scripts/build-rootfs.sh`, `scripts/build-apk.sh --artifacts <dir>`, `scripts/device-selftest.sh`, `app/src/main/assets/titan/device-selftest.sh`, `.github/workflows/build.yml`, `.gitattributes`, and updated `scripts/bump-version.mjs` (`--minor`, `--major`, explicit semver).
- **Documentation:** `docs/ARCHITECTURE.md`, `docs/RUNTIME.md`, `docs/design-system.md`, `THIRD-PARTY-NOTICES.md`, `CHECKLIST.md`, and `TEST-REPORT.md`.

### Changed
- Bumped version from `v0.1.3` (`versionCode = 4`) to `v0.2.0` (`versionCode = 5`).
- Unified **Run (▶)** to execute commands in the single active real PTY session (HTML/Markdown still open in-app preview). Removed separate `OUTPUT` tab, stdin box, and browser-shim messaging.
- Updated `DesktopScreen` with "Open terminal here", SAF Folder import, linked-folder badge/info dialog, and undo delete banner.
- Reorganized `SettingsSidebarView` into v0.2.0 categorized settings (`defaultShellProfile`, `terminalThemeId`, `showComposeBar = false`, `keyboardCompatMode`, `showRealLinuxPath`, `keepCpuAwake`, `volumeKeysAsCtrl`, `reduceMotion`, `packageMirrorUrl`, `pipNoCacheDir`, `customRunMappings`).
- Updated `TitanCodeCoreTest.kt` and `ExampleRobolectricTest.kt` and added `TitanRuntimeV2Test.kt` covering T01–T11, T16, T18–T22, T25, T31–T32, T40, and T52.

### Removed
- `app/src/main/java/com/example/terminal/TitanShellBackend.kt` (simulated offline shell)
- `app/src/main/java/com/example/run/NodeRunner.kt` (browser/JS shim runner)
- `app/src/main/java/com/example/run/LanguagePackRunner.kt` (WASM/CDN pack runner)
- `app/src/test/java/com/example/NodeRunnerEventLoopTest.kt` (tests for removed NodeRunner)
- `server/index.js` (legacy companion WebSocket PTY server)
- `server/package.json` (legacy companion server manifest)
- All references to `PtyWebSocketBackend`, `LocalShellBackend`, `TermuxBridgeBackend`, WASM packs, and external runtime CDNs (`cdn.jsdelivr.net`, `pyodide`, `esm.sh`).

## v0.1.3 (2026-12-18)
### Fixed
- **NodeRunner Event Loop (Early Exit):** Emulated the Node.js event loop inside the runner worker so scripts never exit early with code `0` while async work is still pending.
- Wrapped and tracked `fetch`, `XMLHttpRequest`, `setTimeout`/`clearTimeout`, `setInterval`/`clearInterval`, `setImmediate`/`clearImmediate` (including `timers`, `timers/promises`, and `.unref()`/`.ref()` handles), async `fs`/`fs.promises` I/O, and active `readline` interfaces (`rl.question`, `rl.prompt`, `rl.on("line", ...)` until `rl.close()`).
- Added global `unhandledrejection` and `error` event handlers inside the worker so rejections in unawaited async calls (such as `main();`) and timer callbacks report `[user code] ... -> Error: ...` and exit with code `1`.
- Fixed a race condition between `NodeRunner.start()` and `NodeRunner.stop()` (`runGeneration` guard) so tapping **Stop** reliably cancels a running script with exit code `130`.

## v0.1.2 (2026-12-18)
### Fixed
- **P0-A (NodeRunner):** Fixed `Uncaught ReferenceError: payload is not defined` inside Worker bootstrap by passing `initialPayload` via explicit `{ type: "init", payload: initialPayload }` postMessage handshake.
- Separated `[user code] file:line:col` runtime errors from `[TitanCode internal]` runner errors with a one-tap **Report issue** clipboard copy button.
- Fixed Blank project creation so blank projects start cleanly with **0 files** (never auto-creating starter files).

### Added
- **TitanShell (Offline Default Terminal):** Built-in terminal with switchable **PowerShell** (`PS C:\TitanCode\<project>>` + optional `#012456` blue theme) and **Bash** (`user@titan:~/<project>$`) profiles, pipes (`|`), redirects (`>`, `>>`), chaining (`&&`, `;`), env expansion, globs, tab-completion, `↑/↓` history, `Ctrl+C`/`Ctrl+L`, `git`, `npm`, `node`, `ts-node`, `curl`, `titan lang`, and typo suggestions.
- **Desktop Home & Project Manager:** Launch screen showing all projects with search, Grid⇄List toggle, `Last opened`/`Created`/`Name` sorting, timestamps, language badges, **＋ New Project** (Blank 0-file, Templates, Upload ZIP with wrapper unwrap & zip-slip guard, Clone from HTTPS Git URL), and ⋮ menu (Open, Rename, Duplicate, Export ZIP, Customize Icon/Color, Delete).
- **Name Uniqueness Validation:** Real-time collision checks & auto-suggested unique names across Desktop projects and across files + folders in the same directory, plus Conflict Resolution (`Replace`, `Keep both`, `Skip`) on Move/Paste/ZIP import.
- **Workspace Navigation Redesign:** Home button back to Desktop + **2 Main Tabs** (`Codebase` & `Terminal`) configurable Top/Bottom (default Bottom), horizontal swipe toggle, and landscape/tablet Split View toggle.
- **Enhanced File Explorer & Dotenv Security:** Filename-first icon badges (`.env` 🔐 `#ECD53F` Dotenv, `.gitignore` 🙈 `#F54D27`), indent guides, file sizes, persisted expanded folders, Expand/Collapse All, inline File Outline symbols, Copy/Cut/Paste/Move, File Info dialog, and `.env` Masked/Visible toggle (with symbol extraction showing key names only, never values).
- **Language Manager:** Built-in, downloadable offline WASM packs (`TypeScript`, `Python 3`, `SQLite`, `Lua`, `Ruby`, `PHP`) with progress, storage tracking, Wi-Fi-only toggle, and one-tap `"Install <Lang>?"` prompts.
- **Brand Identity & Splash:** Custom `{t:}` SVG logo, Android adaptive & monochrome icons, Play Store 512px icon, 600ms fade-in splash screen, build commit hash, and CHANGELOG viewer.

## v0.1.1
### Fixed
- Run: `require is not defined` -> new Node-compatible in-app runner (CJS + ESM, readline/fs/path shims)
- Terminal: clear hints when node/npm/git are missing in the local shell; `node file.js` handled by in-app runner

### Added
- Terminal settings with Test connection + connection status chip
- Output panel input bar, Stop button, clickable stack traces

### Changed
- Bracket match highlight style

## v0.1.0 (2026-12-17)
- Initial TitanCode Android workbench built with Jetpack Compose and Material 3
- VS Code Dark+, Light+, and High Contrast themes with bundled JetBrains Mono, Fira Code, and IBM Plex Mono fonts
- Persistent workspace file system with Explorer CRUD, ZIP import/export, and device folder import
- Syntax-highlighted code editor with rainbow brackets, line numbers, folding, indent guides, minimap, autocomplete, find/replace (regex), and go-to-line
- Real integrated terminal with ANSI 16/256/24-bit color parser, 5,000-line scrollback, extra-keys touch bar, PTY WebSocket backend (`server/`), and experimental local `/system/bin/sh` backend
- Command Palette (`⌘P`), Problems diagnostics, Run HTML Preview, JS Sandbox Runner, Source Control snapshot diff, and versioning scripts
