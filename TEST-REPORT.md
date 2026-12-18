# TitanCode v0.1.2 — Test & Verification Report

**Version:** `0.1.2` (`versionCode = 3`)  
**Artifact:** `apk/TitanCode-v0.1.2.apk` (21 MB, built via `bash scripts/build-apk.sh`, previous APKs `v0.1.0` & `v0.1.1` preserved)

## Summary Matrix

| Area / Check | Method | Result | Notes |
| --- | --- | --- | --- |
| Kotlin & Compose Debug Build | `./gradlew :app:assembleDebug` via `compile_applet` & `build-apk.sh` | **PASS** | Compiled cleanly with custom `{t:}` adaptive + monochrome icons and version metadata |
| P0-A Worker `payload` Handshake & Attribution | Robolectric (`ExampleRobolectricTest`) | **PASS** | Verified `worker.postMessage({ type: "init", payload: initialPayload })`, `[user code]`, and `[TitanCode internal]` formatting inside `NodeRunner.buildHostHtml` |
| P0-A Runtime Execution inside Android WebView (`fetch`, `BigInt`, `readline`, ESM/CJS) | Live Android WebView / Emulator | **NOT RUN** | No Android emulator / ADB or Chromium browser binary is available in this container |
| P0-B TitanShell PowerShell/Bash, Pipes, Redirects, Globbing, Tab-Completion, `git` | JUnit (`TitanCodeCoreTest`) | **PASS** | Verified `PS C:\TitanCode\demo>`, Bash prompt switch, `>` / `>>`, `\|`, `$API_ENV`, `git commit`, tab-complete, typo hint |
| P0-C/D Blank (0-file) Projects, Templates, Duplication & Name Uniqueness | JUnit + Robolectric (`TitanCodeCoreTest`, `ExampleRobolectricTest`) | **PASS** | Verified Blank projects start with `0` files, Template seeds files, duplicate names auto-increment, dot-only & reserved names blocked |
| P0-D ZIP Single-Top-Folder Unwrap & Zip-Slip Guard | JUnit (`TitanCodeCoreTest`) | **PASS** | Verified `WorkspaceRepository.stripSingleTopFolder` & natural string sorting |
| P0-F/G `.env` Masking, Key-Only Outline & `FileTypeCatalog` Icons | JUnit (`TitanCodeCoreTest`) | **PASS** | Verified `.env` 🔐 & `.gitignore` 🙈 filename resolution, same-length `•` masking, and `SymbolExtractor` emitting keys without secret values |
| P0-H Language Pack Catalog & Tier Availability | Robolectric (`ExampleRobolectricTest`) | **PASS** | Verified built-in, downloadable WASM, and remote-only packs |
| Live Touch UI / E2E Playwright / Device Recording | Live Emulator / Device | **NOT RUN** | No Android emulator or ADB available in build container |
