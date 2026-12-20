# TitanCode v0.2.0 — Test Report

**Build:** `v0.2.0` (`versionCode = 5`, `applicationId = com.aistudio.titancode.k7m2vx`)  
**Command executed:** `./gradlew :app:testDebugUnitTest --console=plain`  
**Result:** **24 tests executed — 24 PASS, 0 FAIL, 0 ERROR, 0 SKIPPED** (13s, BUILD SUCCESSFUL)  
**Environment:** AI Studio Linux container (no Android NDK, CMake, `debootstrap`, `qemu-aarch64-static`, emulator, or ADB).

| ID | Area | Test | Result | Notes |
|---|---|---|---|---|
| T01 | RuntimeInstaller | Safe TAR extraction with symlinks & POSIX modes | PASS | `TitanTarExtractionTest.t01_t02_tarExtractionGuardsTraversalAndSymlinkEscapes` (0.036s, pure JVM against `commons-compress:1.27.1`). |
| T02 | RuntimeInstaller | Reject `../` path traversal & escaping symlinks | PASS | Verified `SecurityException` thrown for both `../../etc/pwned` and `../../../etc/passwd`. |
| T03 | RuntimeInstaller | Atomic metadata & checkpoint persistence | PASS | `TitanRuntimeV2Test.t03_runtimeInstallerPersistsMetadataCleanly` (0.042s, Robolectric SDK 36). |
| T04 | ProotCommandBuilder | Safe argv, POSIX quoting, strips `LD_PRELOAD`, guest env isolation | PASS | `TitanRuntimeV2Test.t04_t25_prootCommandBuilderSafetyAndOverlays` (0.087s). Confirmed `MY_KEY=value` enters guest `/usr/bin/env -i` only, not host `proot` env. |
| T05 | SystemFilesGenerator | `resolv.conf` uses Android DNS only (no `8.8.8.8`/`1.1.1.1`) | PASS | `TitanRuntimeV2Test.t05_resolvConfNoHardcodedPublicDns` (0.031s). |
| T06 | PtyFlowController | 50 MB throughput with 64 KB chunks / 1 MB credit backpressure | PASS | `TitanRuntimeV2Test.t06_t07_flowControlAndRingBufferWraparound` (7.163s, unacked returns to `0`). |
| T07 | ByteRingBuffer | Wraparound preserves latest output bytes | PASS | Verified inside `t06_t07_flowControlAndRingBufferWraparound`. |
| T08 | TitanInput | `inputType` dispatch (`INSERT_TEXT`, etc.) | PASS | `TitanRuntimeV2Test.t08_to_t11_titanInputImeHardening` (0.042s). |
| T09 | TitanInput | Phantom `U+200B` sentinel emits `\x7F` and restores phantom | PASS | Verified inside `t08_to_t11_titanInputImeHardening`. |
| T10 | TitanInput | `keyCode 229` / 50 ms dedup prevents duplicate chars | PASS | Verified inside `t08_to_t11_titanInputImeHardening`. |
| T11 | TitanInput | Sticky `Ctrl` latch (one char) & double-tap lock | PASS | Verified inside `t08_to_t11_titanInputImeHardening`. |
| T12–T15 | Terminal UI | Inline typing, optional Compose bar OFF, keyboard re-fit, tabs | NOT RUN | Code implemented in `TerminalPanelView`; requires emulator/device for interactive verification. |
| T16 | TerminalThemes | Exact hex values (Campbell, Windows/Classic PowerShell, Dark+, Light) + JSON import | PASS | `TitanRuntimeV2Test.t16_terminalThemesExactHexAndJsonImport` (0.060s). |
| T17 | Terminal UI | Selection handles, copy/paste, bracketed paste | NOT RUN | Logic implemented; physical touch selection requires device. |
| T18 | RunCommandMapper | Clickable localhost URLs & `file:line:col` extraction | PASS | `TitanRuntimeV2Test.t18_to_t20_runCommandMapperAndOutputLinks` (0.038s). |
| T19 | RunCommandMapper | Extension → command mapping + custom overrides | PASS | Verified `.mjs`, `.py`, `.sh`, `.ps1`, `.ipynb` unsupported message, custom `ts` override. |
| T20 | Run / Languages | Missing language sheet & catalog integration | PASS | Unit-verified command resolution; live `apt-get` install on device is `NOT RUN`. |
| T21 | LanguageManager | Bundled `catalog.json` parses 20 Debian packages, no CDN URLs | PASS | `TitanRuntimeV2Test.t21_t22_catalogAndTitanPackRoundTrip` + `ExampleRobolectricTest` (0.053s). |
| T22 | TitanPackArchive | `.titanpack` export/import round-trip | PASS | Verified inside `t21_t22_catalogAndTitanPackRoundTrip`. |
| T23 | NameValidator | Project & folder uniqueness, case-insensitive | PASS | `TitanCodeCoreTest.nameValidatorEnforcesProjectAndFolderUniqueness` (0.003s). |
| T24 | SAF Import | Device folder picker import with conflicts & cancel | NOT RUN | `SafStorageHelper.kt` implemented; live picker requires device. |
| T25 | Overlays | Linked-folder overlay bind list redirects heavy dirs | PASS | Verified in `t04_t25` + `ExampleRobolectricTest.linked project creates overlay dir and marks metadata` (0.060s). |
| T26 | ZIP Helpers | Wrapper folder strip & natural sort | PASS | `TitanCodeCoreTest.workspaceHelpersStripWrapperFolderAndNaturalSort` (0.002s). |
| T27 | DocumentsProvider | Files app CRUD & rename rules | NOT RUN | `TitanDocumentsProvider.kt` implemented; requires device Files app. |
| T28 | Desktop | Blank project has 0 files + soft-delete undo | PASS | `ExampleRobolectricTest.blank project starts with zero files and supports soft delete restore` (0.306s). |
| T29–T30 | Navigation & Onboarding | Back-button flow, Onboarding kill-resume | NOT RUN | Implemented in `MainActivity` & `OnboardingAndDoctorScreens`; requires device UI testing. |
| T31 | RuntimeDoctor | Redacted diagnostics copy omits env values | PASS | `TitanRuntimeV2Test.t31_t32_doctorRedactionAndPhantomGuide` (0.069s). |
| T32 | Phantom Process Guide | SDK-specific steps for API 30, 32, 34, 36 | PASS | Verified inside `t31_t32_doctorRedactionAndPhantomGuide`. |
| T33–T34 | FGS & Env Vars | Ongoing notification / Stop all / masked env vars | NOT RUN | Requires device OS notification check. |
| T35 | FileTypeCatalog | `.env` / dotfile detection & highlighting | PASS | `TitanCodeCoreTest.fileTypeCatalogResolvesSpecialFilenamesFirst` & `dotenvMaskingPreservesLengthAndExtractsKeyNamesOnly`. |
| T36 | Syntax & Diagnostics | Syntax spans & unclosed bracket/JSON diagnostics | PASS | `TitanCodeCoreTest` (`0.027s`, `0.004s`). |
| T37 | SymbolExtractor | Functions & headings outline + ANSI buffer parse | PASS | `TitanCodeCoreTest` (`0.002s`, `0.004s`). |
| T38–T39 | Accessibility & Split | TalkBack, 200% font, landscape/tablet split | NOT RUN | Requires device/emulator inspection. |
| T40 | Cleanup | Legacy fake shells/runners/`server/` deleted | PASS | `TitanRuntimeV2Test.t40_t52_legacyRemovedAndNoForbiddenUrlsInMain` (0.126s). |
| T41 | Versioning | `VERSION = 0.2.0`, `versionCode = 5` | PASS | Verified manually (no root `package.json` in Gradle Android repo). |
| T42 | Brand Assets | Adaptive + monochrome `{t:}` icons & 512 px PNG | PASS | Verified in `res/mipmap-anydpi-v26/` and `apk/titancode-icon-512.png`. |
| T43 | Docs | `ARCHITECTURE`, `RUNTIME`, `design-system`, `THIRD-PARTY-NOTICES`, `CHECKLIST`, `TEST-REPORT` | PASS | All present on disk. |
| T52 | Security Scan | Zero forbidden CDN/fake-shell URLs in `app/src/main` | PASS | Verified inside `t40_t52_legacyRemovedAndNoForbiddenUrlsInMain`. |
| T50 | Device | Runtime installs on real arm64 phone; self-test green | NOT RUN | Container lacks NDK/rootfs/emulator/ADB. Run `scripts/device-selftest.sh` on a CI-built APK. |
| T51 | Device | `node -v`, `npm -v`, `python3 -V`, `pwsh -v`, `git --version` | NOT RUN | Requires live Debian rootfs on device. |
| T53 | Device | `npm i @ton/ton @ton/crypto @ton/core` + `ton-vanity.mjs` | NOT RUN | Requires live Debian rootfs + network on device. |
| T54 | Device | `node transactions.js` & `.mjs` (`readline` + `fetch` + `BigInt`) | NOT RUN | Requires live Debian rootfs on device. |
| T55 | Device | `pip install requests` + import check | NOT RUN | Requires live Debian rootfs on device. |
| T56 | Device | Install Go via Languages, run `.go` file | NOT RUN | Requires live Debian rootfs on device. |
| T57 | Device | Symlink + chmod + exec in private project; `npm ci` via overlays | NOT RUN | Requires live Debian rootfs on device. |
| T58 | Device | Phantom-process: 40 sleeping child processes survive | NOT RUN | Requires Android 12–16 device after applying guide. |
| T59 | Device | Keyboard matrix (Gboard, Samsung, SwiftKey, HeliBoard) | NOT RUN | Requires physical devices; use `titan input-test`. |
| T60 | Device | 16 KB page-size emulator boot + proot | NOT RUN | Requires Android 15/16 16 KB emulator + NDK-built `.so`. |
| T61 | Device | Install across Android 8/10/12/14/15/16 + upgrade preservation | NOT RUN | Requires multi-API device matrix. |
| T62 | Device | Offline airplane mode with installed tools | NOT RUN | Requires live Debian rootfs on device. |

## Additional Passing Unit Tests
- `ExampleUnitTest.addition_isCorrect` (0.001s)
- `ExampleRobolectricTest.read string from context` (0.040s)

## Bug Fixes Found During Testing
1. Fixed `CodeFontId.displayName` → `CodeFontId.label` in `RunAndSettingsViews.kt`.
2. Added `RuntimeInstaller.installFromBundledAsset()` and wired `cancel()` in `WorkbenchViewModel.kt`.
3. Unwrapped `TerminalThemes.parseWindowsTerminalJson(raw).getOrThrow()` in `WorkbenchViewModel.kt`.
4. Fixed producer/consumer deadlock in `TitanRuntimeV2Test.t06_t07_flowControlAndRingBufferWraparound` by passing emitted sequence IDs over a `LinkedBlockingQueue`.
5. Annotated `TitanRuntimeV2Test` with `@RunWith(RobolectricTestRunner::class)` / `@Config(sdk = [36])` for real `org.json.JSONObject`, updated `t04_t25` to verify `MY_KEY=value` is isolated to guest argv, and extracted `t01_t02` into pure-JVM `TitanTarExtractionTest.kt` to avoid Robolectric `android-all` shadowing `commons-compress:1.27.1`.
