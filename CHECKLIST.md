# TitanCode v0.2.0 — Implementation Checklist

Status legend:
- **DONE** — Implemented in codebase (and verified by unit/Robolectric tests where applicable).
- **PARTIAL** — Code implemented, but full end-to-end runtime verification requires native/rootfs artifacts or a physical ARM64 device.
- **NOT DONE** — Blocked by missing container tooling (see **Deviations** below).
- **NOT RUN** — Requires a physical ARM64 Android device or emulator (`scripts/device-selftest.sh`).

---

## Requirements (R1–R14)

| ID | Requirement | Status | Notes |
|---|---|---|---|
| R1 | Single real Linux terminal (proot + Debian 13 trixie arm64 + PTY) | PARTIAL | Native JNI PTY (`titanpty.c`), `ProotCommandBuilder`, `SessionManager`, `TerminalService`, `TerminalPanelView` implemented. Native `.so` and Debian rootfs not compiled in AI Studio container (no NDK/cmake/`debootstrap`/`qemu`). |
| R2 | Offline Language Manager + `titan` CLI + `.titanpack` | DONE | Bundled `catalog.json` (20 packages), `titan.sh`, `LanguagePackManager.kt`, `TitanPackArchive` round-trip verified by unit tests. Live `apt-get` install requires device rootfs (`NOT RUN`). |
| R3 | Storage & projects (app-private + SAF import/export + linked overlays + DocumentsProvider) | DONE | `ProjectRepository`, `SafStorageHelper`, `TitanDocumentsProvider`, and overlay binds implemented. Device SAF picker/Files-app verification is `NOT RUN`. |
| R4 | UI/UX redesign (Desktop home, inline terminal, Onboarding, Doctor, Settings) | DONE | `DesktopScreen`, `TerminalPanelView`, `OnboardingScreen`, `DoctorScreenDialog`, `SettingsSidebarView`, `docs/design-system.md`. |
| R5 | Inline terminal typing (no forced input box; optional Compose bar OFF by default) | DONE | `TitanInput` handles direct typing; `showComposeBar = false` default. Physical keyboard matrix (Gboard/Samsung/SwiftKey/HeliBoard) is `NOT RUN`. |
| R6 | PowerShell 7 & Bash real shell profiles | PARTIAL | Both profiles modeled in `ProotCommandBuilder` with honest Bash fallback if `pwsh` is absent. Live `pwsh -v` requires device rootfs (`NOT RUN`). |
| R7 | Remove all fake shells, JS worker runners, WASM packs, `server/`, CDN refs | DONE | Deleted `TitanShellBackend.kt`, `NodeRunner.kt`, `LanguagePackRunner.kt`, `NodeRunnerEventLoopTest.kt`, `server/index.js`, `server/package.json`. Verified by `t40_t52`. |
| R8 | Keep v0.1.2 features (Desktop, naming rules, icons/colors, outlines, `.env` masking, blank=0 files, `{t:}` logo) | DONE | Preserved and verified by `TitanCodeCoreTest` and `ExampleRobolectricTest`. |
| R9 | Theme presets (Campbell, Windows PowerShell, Classic PowerShell, Dark+, Light) + JSON import | DONE | Exact hex values & Windows Terminal JSON parsing verified by `t16`. |
| R10 | Run (▶) executes in real active terminal session; HTML/Markdown preview | DONE | `RunCommandMapper` + `HtmlPreviewDialog`. No separate `OUTPUT` tab or fake stdin box. |
| R11 | Security (SHA-256, path-traversal & symlink rejection, no `LD_PRELOAD`, redacted reports, no hardcoded DNS) | DONE | Verified by `TitanTarExtractionTest` (`t01_t02`), `t04_t25`, `t05`, `t31_t32`, `t40_t52`. |
| R12 | CI & build scripts (`build-native.sh`, `build-rootfs.sh`, `build-apk.sh --artifacts`, `build.yml`) | DONE | Scripts and GitHub Actions workflow created. Execution of native/rootfs scripts requires Linux host with NDK/cmake/`debootstrap`/`qemu`. |
| R13 | Version bump `0.2.0`, preserve old APKs, deliver `apk/TitanCode-v0.2.0.apk` | DONE | `VERSION = 0.2.0`, `versionCode = 5`, `apk/TitanCode-v0.1.0.apk`–`v0.1.3.apk` preserved, `apk/TitanCode-v0.2.0.apk` built (22M, unbundled runtime). |
| R14 | Honest Onboarding, Runtime Doctor, SDK-aware phantom-process guide & docs | DONE | `OnboardingAndDoctorScreens.kt`, `RuntimeDoctor`, `docs/*`, `THIRD-PARTY-NOTICES.md`, `CHECKLIST.md`, `TEST-REPORT.md`. |

---

## Sections 4–9 Summary

- **Section 4 (Runtime "TitanRuntime"):**
  - 4.1 Native PTY/proot C & JNI layer (`titanpty.c`, `CMakeLists.txt` with 16 KB ELF alignment, `TitanPtyNative.kt`, `FakePty.kt`): **DONE** (`.so` build **NOT DONE** in container).
  - 4.2 Debian 13 (`trixie`) arm64 rootfs builder (`scripts/build-rootfs.sh`): **DONE** (script written; execution **NOT DONE** in container).
  - 4.3 Atomic resumable installer (`RuntimeInstaller.kt`, `commons-compress`, `xz`, SHA-256, >= 2.5x space check, traversal/symlink guards, `installFromBundledAsset()`): **DONE**.
  - 4.4 `ProotCommandBuilder.kt` (safe argv, strips `LD_PRELOAD`, overlay binds, POSIX quoting): **DONE**.
  - 4.5 `SystemFilesGenerator.kt` (Android DNS only, no hardcoded `8.8.8.8`/`1.1.1.1`): **DONE**.
  - 4.6 Self-healing (`PROOT_NO_SECCOMP` fallback flag, Repair, typed `"RESET"` confirmation): **DONE**.
  - 4.7 Foreground service `TerminalService.kt` + ongoing notification + Stop all + wake-lock option: **DONE**.
- **Section 5 (Storage & Projects):**
  - 5.1 App-private projects + soft-delete undo: **DONE**.
  - 5.2 SAF folder import/export (`SafStorageHelper.kt`, skip-list, optional `.git`, traversal guard) + linked-folder ext4 overlays: **DONE**.
  - 5.3 `TitanDocumentsProvider.kt` exposing project folders to system Files app: **DONE**.
  - 5.4 Naming rules & case-insensitive Explorer sibling collision warning (`⚠️` + Fix name): **DONE**.
- **Section 6 (Terminal):**
  - 6.1 Removed legacy fake shells, runners, `server/`, CDN refs: **DONE**.
  - 6.2 Inline terminal UI, session tabs (max 8), split/kill/clear, 2 MB ring buffer, Jump-to-bottom chip: **DONE**.
  - 6.3 `TitanInput.kt` (U+200B phantom sentinel, 50 ms dedup, sticky Ctrl/Alt/Shift, bracketed paste): **DONE**.
  - 6.4 PowerShell 7 & Bash profiles (+ Python/Node REPL entries): **DONE**.
  - 6.5 `RunCommandMapper.kt` + clickable localhost & `file:line:col` links: **DONE**.
- **Section 7 (Language Manager):**
  - Bundled `catalog.json` (20 packages), `titan.sh`, `.titanpack` export/import, SHA-256, mirror override: **DONE**.
- **Section 8 (Manifest / Permissions / Flavors):**
  - Single build flavor (Play-compliant, no `MANAGE_EXTERNAL_STORAGE` in main manifest), `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE_SPECIAL_USE`, `TitanDocumentsProvider`: **DONE**.
  - Optional sideload overlay snippet documented in `docs/RUNTIME.md`: **DONE**.
- **Section 9 (UI / UX Redesign):**
  - 9.1–9.3 Design system, Onboarding (5 steps, skippable, honest `MissingArtifacts` card), Doctor, Desktop, Settings: **DONE**.
  - 9.4 Accessibility (48 dp touch targets, `contentDescription`, `testTag`, `reduceMotion`): **DONE** (automated `axe` audit **NOT RUN** — Compose native app).

---

## Test Verification Matrix (T01–T62)

| Test | Status | Notes |
|---|---|---|
| T01 | PASS | `TitanTarExtractionTest.t01_t02_tarExtractionGuardsTraversalAndSymlinkEscapes` |
| T02 | PASS | `TitanTarExtractionTest.t01_t02_tarExtractionGuardsTraversalAndSymlinkEscapes` |
| T03 | PASS | `TitanRuntimeV2Test.t03_runtimeInstallerPersistsMetadataCleanly` |
| T04 | PASS | `TitanRuntimeV2Test.t04_t25_prootCommandBuilderSafetyAndOverlays` |
| T05 | PASS | `TitanRuntimeV2Test.t05_resolvConfNoHardcodedPublicDns` |
| T06 | PASS | `TitanRuntimeV2Test.t06_t07_flowControlAndRingBufferWraparound` |
| T07 | PASS | `TitanRuntimeV2Test.t06_t07_flowControlAndRingBufferWraparound` |
| T08–T11 | PASS | `TitanRuntimeV2Test.t08_to_t11_titanInputImeHardening` |
| T12–T15 | PARTIAL | Implemented in `TerminalPanelView` / `SettingsModels`; visual/IME verification on device is `NOT RUN`. |
| T16 | PASS | `TitanRuntimeV2Test.t16_terminalThemesExactHexAndJsonImport` |
| T17 | PARTIAL | Bracketed paste & selection implemented; physical touch handles on device `NOT RUN`. |
| T18–T20 | PASS | `TitanRuntimeV2Test.t18_to_t20_runCommandMapperAndOutputLinks` |
| T21–T22 | PASS | `TitanRuntimeV2Test.t21_t22_catalogAndTitanPackRoundTrip` + `ExampleRobolectricTest` |
| T23 | PASS | `TitanCodeCoreTest.nameValidatorEnforcesProjectAndFolderUniqueness` |
| T24 | PARTIAL | `SafStorageHelper.kt` implemented; live Android SAF picker test `NOT RUN`. |
| T25 | PASS | `TitanRuntimeV2Test.t04_t25_prootCommandBuilderSafetyAndOverlays` + `ExampleRobolectricTest` |
| T26–T28 | PARTIAL | ZIP helpers & blank/soft-delete verified by unit tests; full UI flow on device `NOT RUN`. |
| T29–T30 | PARTIAL | Implemented in `MainActivity` / `OnboardingAndDoctorScreens`; device kill-resume `NOT RUN`. |
| T31–T32 | PASS | `TitanRuntimeV2Test.t31_t32_doctorRedactionAndPhantomGuide` |
| T33–T34 | PARTIAL | `TerminalService` & masked env vars implemented; live FGS notification check `NOT RUN`. |
| T35–T37 | PASS | `TitanCodeCoreTest` (fileTypeCatalog, dotenvMasking, symbolExtractor) |
| T38–T39 | PARTIAL | 48 dp touch targets, `contentDescription`, `testTag`, adaptive layouts implemented; TalkBack/200% font/tablet device verification `NOT RUN`. |
| T40 | PASS | `TitanRuntimeV2Test.t40_t52_legacyRemovedAndNoForbiddenUrlsInMain` |
| T41 | DONE | `VERSION = 0.2.0`, `app/build.gradle.kts` `versionCode = 5` / `TITAN_VERSION = "0.2.0"`. (No root `package.json`; see **Deviations**.) |
| T42 | PASS | Adaptive + monochrome `{t:}` icons verified in `res/mipmap-anydpi-v26/` and `apk/titancode-icon-512.png`. |
| T43 | DONE | `docs/ARCHITECTURE.md`, `docs/RUNTIME.md`, `docs/design-system.md`, `THIRD-PARTY-NOTICES.md`, `CHECKLIST.md`, `TEST-REPORT.md` present. |
| T50 | NOT RUN | `[DEVICE]` Requires physical ARM64 phone with CI-built native libs + rootfs. |
| T51 | NOT RUN | `[DEVICE]` Requires live Debian rootfs (`node -v`, `npm -v`, `python3 -V`, `pwsh -v`, `git --version`). |
| T52 | PASS | `TitanRuntimeV2Test.t40_t52_legacyRemovedAndNoForbiddenUrlsInMain` checks zero forbidden URLs in `app/src/main`. |
| T53–T62 | NOT RUN | `[DEVICE]` Requires physical ARM64 device / 16 KB page-size emulator + CI-built runtime artifacts. Run `scripts/device-selftest.sh`. |

---

## Deviations

1. **Native Kotlin/Compose instead of Capacitor + WebView/xterm.js:** The repository started as a native Android Kotlin + Jetpack Compose app (`namespace = "com.example"`, `applicationId = "com.aistudio.titancode.k7m2vx"`). All v0.2.0 features were implemented natively rather than wrapping in Capacitor.
2. **Single build flavor (no `productFlavors`):** Environment constraints forbid adding Gradle product flavors. The default build stays Google Play compliant; an optional sideload manifest overlay snippet is documented in `docs/RUNTIME.md`.
3. **Unbundled native binaries & Debian rootfs in AI Studio APK:** This container lacks Android NDK, CMake, `debootstrap`, `qemu-aarch64-static`, `xz`, `zstd`, and `git-lfs`. `apk/TitanCode-v0.2.0.apk` is built without `libtitanpty.so`, `libproot.so`, `libproot-loader.so`, or `assets/rootfs/*.tar.xz` and honestly reports `RuntimeState.MissingArtifacts` until built via `scripts/build-native.sh` + `scripts/build-rootfs.sh` + `scripts/build-apk.sh --artifacts` (or `.github/workflows/build.yml`).
4. **No root `package.json` or `.git` repository:** Because this is a pure Gradle Android project without Node/npm root scaffolding or `.git`, version checks apply to `VERSION` and `app/build.gradle.kts` rather than `package.json`, and automated commits are not possible in-container.
5. **No Android Emulator / ADB in container:** All device-only tests (`T50`, `T51`, `T53`–`T62`) and visual/TalkBack checks are honestly marked `NOT RUN`.
