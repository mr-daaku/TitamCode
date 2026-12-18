# TitanCode v0.1.3 — Test & Verification Report

**Version:** `0.1.3` (`versionCode = 4`)  
**Artifact:** `apk/TitanCode-v0.1.3.apk` (built via `bash scripts/build-apk.sh`; previous APKs `v0.1.0`, `v0.1.1`, `v0.1.2` preserved)

## NodeRunner Event-Loop Acceptance Tests

Executed against the real `workerEntry()` JavaScript extracted from `NodeRunner.buildHostHtml(...)` inside Node.js `v22.24.0` (Tests 1–4 + fs/readline loop) and Robolectric `SDK 36` `Looper` + `NodeRunner` lifecycle (Test 5):

| # | Acceptance Criterion | Method | Result | Notes |
| --- | --- | --- | --- | --- |
| 1 | `readline.question` -> `await fetch("https://api.github.com")` -> prints HTTP status after response (no early exit) | `NodeRunnerEventLoopTest` (Node v22 + live `api.github.com`) | **PASS** | Waited for `stdin_reply` `"octocat"`, logged `"Fetching transactions..."`, waited for HTTPS 200 response (`"Response status: 200 for octocat"`), then exited `0` |
| 2 | Same script where `main()` is called without `await` (`main();`) still waits | `NodeRunnerEventLoopTest` (Node v22 + live `api.github.com`) | **PASS** | Waited through `rl.question` and `fetch("https://api.github.com")` inside unawaited `main()`, printed `"Main done status: 200 titan"`, then exited `0` |
| 3 | `setTimeout` 3000 ms prints after 3 s, exit code `0` afterwards | `NodeRunnerEventLoopTest` (Node v22) | **PASS** | Stayed alive >= 2900 ms, logged `"Timer fired after 3s"` before `done`, exited `0` |
| 4 | `fetch` to an invalid URL prints `"Error: ..."` and exits with code `1` | `NodeRunnerEventLoopTest` (Node v22) | **PASS** | Verified both awaited `fetch` (`bad_fetch.mjs`) and unawaited `main()` (`unhandledrejection` on `bad_fetch_unawaited.mjs`): both logged `ERROR` containing `"Error: "` with `[user code]` attribution and exited `1` |
| 5 | Stop button still kills a running script immediately | `NodeRunnerEventLoopTest` (Robolectric SDK 36) | **PASS** | Fixed a `start()`/`stop()` `mainHandler` posting race with `runGeneration`; `stop(emitStopped = true)` emitted `WARN` stop log and `Finished(130)` |

## Regression & Build Matrix

| Area / Check | Method | Result | Notes |
| --- | --- | --- | --- |
| Full Unit & Robolectric Suite | `./gradlew :app:testDebugUnitTest` | **PASS** | All `NodeRunnerEventLoopTest`, `TitanCodeCoreTest`, `ExampleRobolectricTest`, and `ExampleUnitTest` cases passed |
| Debug Build & APK Archive | `bash scripts/build-apk.sh` | **PASS** | Output saved to `apk/TitanCode-v0.1.3.apk` alongside `v0.1.0`, `v0.1.1`, `v0.1.2` |
| Live Android WebView / Emulator UI | Live Emulator / ADB | **NOT RUN** | No Android emulator or ADB is available in this build container |
