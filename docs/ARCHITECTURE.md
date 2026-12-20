# TitanCode v0.2.0 — Architecture

## Overview

TitanCode is a native Android **Kotlin + Jetpack Compose + Material 3** mobile IDE designed around a **single real Linux terminal** backed by an actual PTY and an unprivileged `proot` + Debian 13 (`trixie`, `arm64-v8a`) rootfs.

All fake shells, JS worker runners, WASM language packs, remote runtime servers, and CDN-loaded assets from v0.1.x have been removed.

```
┌──────────────────────────────────────────────────────────────────────┐
│                         Jetpack Compose UI                           │
│  DesktopScreen │ Codebase Workbench │ TerminalPanelView │ Doctor UI  │
└───────────────┬───────────────────────────────┬──────────────────────┘
                │                               │
                ▼                               ▼
┌───────────────────────────────┐  ┌───────────────────────────────────┐
│   ProjectRepository & SAF     │  │         SessionManager            │
│   - App-private projects/     │  │   - Up to 8 live PTY sessions     │
│   - overlays/<projectId>/     │  │   - 2 MB ByteRingBuffer/session   │
│   - SafStorageHelper          │  │   - PtyFlowController (64 KB /    │
│   - TitanDocumentsProvider    │  │     1 MB credit backpressure)     │
└───────────────┬───────────────┘  └───────────────┬───────────────────┘
                │                                  │
                │ bind mounts                      ▼
                │                  ┌───────────────────────────────────┐
                │                  │   TerminalService (FGS)           │
                │                  │   specialUse | ongoing notif      │
                │                  └───────────────┬───────────────────┘
                │                                  │
                │                                  ▼
                │                  ┌───────────────────────────────────┐
                │                  │   ProotPtyBackend / TitanPtyNative│
                │                  │   JNI: app/src/main/cpp/titanpty.c│
                │                  │   openpty() + fork/exec + waitpid │
                │                  │   TIOCSWINSZ | setsid | SIGHUP    │
                │                  └───────────────┬───────────────────┘
                │                                  │
                ▼                                  ▼
┌──────────────────────────────────────────────────────────────────────┐
│             libproot.so + libproot-loader.so (arm64-v8a)             │
│             Debian 13 (trixie) arm64 rootfs                          │
│             - PowerShell 7 (pwsh) & Bash profiles                    │
│             - /usr/local/bin/titan CLI (bundled catalog.json)        │
│             - Project mounted at /workspace/<project>                │
│             - Linked-folder heavy dirs overlaid into app-private ext4│
└──────────────────────────────────────────────────────────────────────┘
```

## Key Architectural Decisions

### 1. Native Kotlin/Compose Deviation from Capacitor WebView
The v0.2.0 specification originally targeted Capacitor + xterm.js. This repository was already a native Android **Kotlin + Jetpack Compose** app (`namespace = "com.example"`, `applicationId = "com.aistudio.titancode.k7m2vx"`). Rather than rewriting the entire working IDE into a WebView wrapper, all v0.2.0 requirements were implemented natively in Kotlin/Compose with:
- Real C/JNI PTY (`app/src/main/cpp/titanpty.c`)
- Native ANSI VT/256/24-bit color buffer & Compose renderer (`AnsiTerminalBuffer.kt`, `TerminalPanelView.kt`)
- Native `TitanInput` IME hardening contract (`TitanInput.kt`)

### 2. Single Real Terminal Execution
- Clicking **Run (▶)** resolves a command via `RunCommandMapper.resolve(path, customRunMappings)` and sends it directly into the active real PTY session.
- **HTML** and **Markdown** files open in the in-app sandboxed preview dialog (`HtmlPreviewDialog`).
- There is no separate `OUTPUT` tab, no fake stdin box, and no JS/Node browser shim.

### 3. `TitanInput` IME Hardening Contract (`terminal/TitanInput.kt`)
- **Zero-width phantom sentinel** (`U+200B`) keeps Android soft keyboards emitting `Backspace` even on an empty prompt (`\x7F` emitted, phantom restored).
- **50 ms deduplication window** prevents duplicate character insertion when OEM keyboards fire both `keydown(229)` and `input`.
- **Sticky modifiers** (`Ctrl`, `Alt`, `Shift`): single tap latches for one keystroke, double tap locks.
- **Compose Input Bar** is strictly optional and **OFF by default** (`showComposeBar = false`).
- **Bracketed paste** (`\x1b[200~ ... \x1b[201~`) for safe multi-line pastes.

### 4. Storage, Linked Folders & Overlays
- **App-private projects**: stored under `filesDir/projects/<id>/` and bind-mounted directly into `/workspace/<name>`.
- **SAF Folder Import/Export** (`SafStorageHelper.kt`): uses `DocumentsContract` to import/export device folders without broad storage permissions, skipping heavy generated folders (`node_modules`, `.venv`, etc.) by default with optional `.git` inclusion and traversal guards.
- **Linked-Folder Overlays**: heavy Linux-only folders (`node_modules`, `.venv`, `target`, `build`, `dist`, `.cache`) are redirected via `proot` bind mounts into `filesDir/overlays/<projectId>/` on fast internal ext4 storage.
- **`TitanDocumentsProvider`**: exposes app-private project folders to Android's system Files app (`authority = com.aistudio.titancode.k7m2vx.documents`) with canonical path containment and `NameValidator` checks.

### 5. Runtime Installer & Security (`runtime/RuntimeInstaller.kt`)
- Uses **Apache Commons Compress** + **Tukaani XZ** for streaming extraction.
- Enforces **SHA-256 verification** (when sidecar/expected checksum is provided), **>= 2.5x archive free-space check**, **path traversal rejection** (`..`, leading `/`, null bytes), and **symlink escape rejection**.
- Extracts atomically into `.tmp-<version>` and swaps into `debian/` while preserving `workspace`, `root`, `home`, and `usr/local/lib/titan-user`.
- `ProotCommandBuilder` strips dangerous host env vars (e.g. `LD_PRELOAD`) and POSIX-quotes project paths safely.

### 6. Honest Missing-Artifacts Behavior
In builds produced without the NDK/rootfs CI pipeline (such as inside the AI Studio cloud container), `RuntimeInstaller` detects the missing `libproot.so`, `libproot-loader.so`, `libtitanpty.so`, and `assets/rootfs/*.tar.xz` and reports `RuntimeState.MissingArtifacts`. Neither Onboarding nor Doctor ever fakes a working shell.
