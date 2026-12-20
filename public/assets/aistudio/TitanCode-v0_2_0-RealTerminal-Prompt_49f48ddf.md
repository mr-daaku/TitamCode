# TitanCode v0.2.0 — "Real Terminal" Rebuild (System Design + Build Prompt)

> Paste everything below the line into AI Studio (Apps) with https://github.com/mr-daaku/TitamCode open.
> Nothing in this document is optional unless it is explicitly marked OPTIONAL. Do not skip, shorten or "stub" any numbered requirement. If something truly cannot be finished, you must say so in `CHECKLIST.md` with the reason (see section 15). Silent omissions are not allowed.

---

## 0. HOW YOU MUST WORK
1. **Read the whole repo first** (src/, android/, scripts/, server/, VERSION, CHANGELOG.md, apk/). Keep everything delivered in v0.1.0 → v0.1.x that is not listed under "REMOVE" (Desktop/projects home, naming rules, file icons/emoji/colors, file tree + outline, Codebase/Terminal navigation top/bottom, `{t:}` logo, versioning scripts, `.env` handling, no default `app.js`).
2. Work in the milestone order of section 14, commit after each milestone, and print a short progress line after each one.
3. Never claim something works unless a test that you actually executed proved it. Anything that needs a real Android device or emulator you cannot run must be marked **NOT RUN** with the reason, and a ready-to-run device self-test must be provided (section 12).
4. Produce these documents: `docs/ARCHITECTURE.md`, `docs/RUNTIME.md`, `CHECKLIST.md` (requirement → files → tests → status), `TEST-REPORT.md`, `THIRD-PARTY-NOTICES.md`, updated `CHANGELOG.md`, `README.md`.

## 1. WHAT THE USER ASKED FOR (requirements R1–R14)
| ID | Requirement |
|---|---|
| R1 | A **real terminal that behaves like Windows PowerShell** (real `pwsh`, with Windows-style prompt, colors, aliases, history, tab-completion) **and** a real Bash. Commands like `node`, `npm`, `python`, `git`, `pip` must really work. |
| R2 | User can **download/install more languages and tools** (Node versions, Python, Go, Rust, Java, C/C++, Ruby, PHP, Lua, .NET, SQLite, etc.) from inside the app. |
| R3 | User can **select a folder from the phone** or **create a new project folder**; terminal and editor work on it. |
| R4 | **Polished, pleasant UI/UX** (the current UI feels bad). Professional, smooth, accessible. |
| R5 | **Only one terminal system** (the real one). Remove the fake shell (TitanShell), the in-app JS sandbox runner, the Remote-PTY server option and the "Android sh" hint cards. |
| R6 | **Typing happens inside the terminal itself at the prompt** (inline, like a real terminal). Remove the separate bottom input box ("Type shell command and press Send"). The box may exist only as an OPTIONAL "Compose bar" toggle, OFF by default, for long pastes. |
| R7 | **No third-party APIs/services.** Everything runs inside the app. APK size may be large; quality matters more. |
| R8 | Research-backed design (section 2 contains the findings; follow its decisions, do not re-decide). |
| R9 | **Nothing left out.** Traceability matrix + tests + honest results. |
| R10 | Keep v0.1.2 features (see section 0.1). |
| R11 | The user's real scripts must run end to end: (a) `npm i @ton/ton @ton/crypto @ton/core` then `node ton-vanity.mjs`; (b) a script using `readline` + `fetch` + `BigInt` (transactions.js style) with `node file.js` and ESM `node file.mjs`. |
| R12 | App keeps working offline for everything that is already installed. |
| R13 | Versioned build `apk/TitanCode-v0.2.0.apk`; old APKs kept. |
| R14 | Honest diagnostics: when something fails on a device (proot, phantom-process kill, storage), the app explains why and how to fix it. |

## 2. RESEARCH FINDINGS → DECISIONS (verified, with sources at the end)
| # | Finding | Decision |
|---|---|---|
| F1 | Android's `/system/bin/sh` has no node/npm/git/python (that is the error the user saw). A real dev terminal on Android needs a Linux userland. | Ship a **Debian arm64 rootfs** run through **proot** (no root needed). This is the same proven approach as Acode (xterm.js + proot + Alpine), proot-distro and UserLAnd. |
| F2 | Android 10+ blocks `execve()` of files in the app data dir for apps targeting API ≥ 29 (W^X / SELinux `app_data_file`). Termux stays on targetSdk 28 for this. Files in the APK's native-library dir **can** be executed. proot maps guest binaries itself with its own loader (mmap), which still works at modern targetSdk. | Ship `proot`, its loader and helper binaries as **`lib*.so` inside `jniLibs/arm64-v8a`** with `android:extractNativeLibs="true"` / `useLegacyPackaging = true`. **Never exec anything from `filesDir`.** Target modern SDK (35+), not 28. |
| F3 | Debian/Ubuntu arm64 are officially supported for PowerShell 7; **Alpine/musl is x64-only** officially. | Rootfs = **Debian 13 "trixie" arm64 (glibc)**, not Alpine, so real `pwsh` works. |
| F4 | Android 12+ "phantom process killer" kills child processes beyond 32 and heavy-CPU ones (signal 9). Android 14+ has Developer options → *Disable child process restrictions*; ADB alternative: `settings put global settings_enable_monitor_phantom_procs false`. | Foreground service + wake lock + in-app **Health check** that detects kills (exit 137/"Killed") and shows the exact fix steps. |
| F5 | `/storage/emulated/0` is FUSE-mounted `noexec` and has **no symlinks**; bind mounts do not fix this. `npm install` fails there (`EACCES ... symlink`). | **Projects live in app-private storage by default** (ext4, symlinks + exec work). Phone folders are **imported/exported or linked with safeguards** (section 5). |
| F6 | xterm.js on Android + Gboard has known IME problems (keyCode 229, composition events, backspace, duplicated text). Working fixes exist: handle `input` events by `inputType`, keep a phantom zero-width char so long-press backspace repeats, de-duplicate with keydown, disable autocorrect. | Use **xterm.js (bundled)** with a dedicated **IME hardening layer** (section 6). Document native Termux `TerminalView` (Apache-2.0) as Plan B behind the same `TerminalInput` interface; do not build Plan B now. |
| F7 | Google Play: native code must support **16 KB page sizes** (targetSdk 35+). | Build native libs with 16 KB ELF alignment (`-Wl,-z,max-page-size=16384`), AGP ≥ 8.5.1, recent NDK; verify with `zipalign -P 16` and a 16 KB emulator image. |
| F8 | Android 14+ requires a declared foreground-service type. | Terminal service uses `foregroundServiceType="specialUse"` (+ `FOREGROUND_SERVICE_SPECIAL_USE`, subtype property) and a persistent notification. |
| F9 | proot adds syscall (ptrace) overhead; file-heavy work (npm install) is slower than native. Reports differ on `PROOT_NO_SECCOMP` (some devices need it, some break with it). | Keep `node_modules`, `.venv`, build output in private storage; set npm defaults for speed; make seccomp mode **adaptive with a self-test** (section 4.6). |
| F10 | Windows Terminal "Campbell" scheme values: bg `#0C0C0C`, fg `#CCCCCC`; ANSI black `#0C0C0C`, red `#C50F1F`, green `#13A10E`, yellow `#C19C00`, blue `#0037DA`, purple `#881798`, cyan `#3A96DD`, white `#CCCCCC`; bright black `#767676`, red `#E74856`, green `#16C60C`, yellow `#F9F1A5`, blue `#3B78FF`, purple `#B4009E`, cyan `#61D6D6`, white `#F2F2F2`. | Use these exact values for the Windows themes. |
| F11 | Termux's `terminal-emulator`/`terminal-view` libs are Apache-2.0. proot is GPL-2.0. | License screen + `THIRD-PARTY-NOTICES.md` + source links for GPL binaries. |

**Interpretation of "no third-party API" (R7):** no runtime calls to cloud services, CDNs, analytics, crash reporters, ads, remote config, remote PTY servers, esm.sh, Pyodide/jsDelivr CDNs, Google Fonts, Firebase. Open-source libraries that are **bundled at build time** (React, xterm.js, CodeMirror, Capacitor, commons-compress…) are fine. Network traffic is allowed **only** when the user acts: package/language downloads from the configured official mirrors, `git` remotes, and whatever the user's own programs do. Add the CI test in T52 that fails the build if the web bundle contains a non-allow-listed host.

## 3. ARCHITECTURE (implement exactly this)
```
┌────────────────────────── Android app (Capacitor 6+, targetSdk 35+) ──────────────────────────┐
│ WebView UI (React/TS)                                                                         │
│  Desktop · Project Workspace (Codebase | Terminal) · Languages · Settings · Onboarding        │
│  xterm.js + TitanInput (IME layer)         CodeMirror 6 editor         File tree + outline    │
│            │  Capacitor plugin "TitanRuntime" (Kotlin)                                        │
├────────────┼──────────────────────────────────────────────────────────────────────────────────┤
│ Kotlin     │  RuntimeInstaller  (extract rootfs, verify sha256, atomic, resumable)            │
│            │  SessionManager    (N PTY sessions, ring buffers, flow control)                  │
│            │  TerminalService   (foreground service, wake lock, notification actions)         │
│            │  StorageBridge     (SAF import/export, All-files link, DocumentsProvider)        │
│            │  NetBridge         (DNS from ConnectivityManager → /etc/resolv.conf)             │
│            │  Health/Doctor     (phantom setting, page size, free space, proot self-test)     │
├────────────┼──────────────────────────────────────────────────────────────────────────────────┤
│ Native     │  libtitanpty.so (JNI: forkpty/openpty, TIOCSWINSZ, waitpid, SIGWINCH)            │
│ (jniLibs)  │  libproot.so  libproot-loader.so  (+ libtalloc.so if needed)  — 16 KB aligned     │
├────────────┼──────────────────────────────────────────────────────────────────────────────────┤
│ proot      │  Debian 13 arm64 rootfs in filesDir/rootfs/debian  (fake root, -0)               │
│ guest      │  bash · pwsh 7 · node LTS + npm · python3 + pip/venv · git · ssh · curl · nano    │
│            │  `titan` CLI (language manager, doctor)   /workspace/<project> (bind mounts)     │
└────────────────────────────────────────────────────────────────────────────────────────────────┘
```
**PTY ⇄ UI data path:** `libtitanpty.so` → Kotlin reader thread → coalesce output every 16 ms (≤ 64 KB chunks, base64 or binary event) → plugin event `ptyData{sessionId, seq, data}` → xterm `write()`. UI sends `write(sessionId, data)`/`resize(sessionId, cols, rows)`. **Flow control:** the UI acks `seq`; the reader pauses when > 1 MB un-acked (prevents WebView freeze during `npm install`/`cat bigfile`). Each session keeps a 2 MB ring buffer so the UI can re-attach after a WebView reload or page switch without losing output.

## 4. RUNTIME ("TitanRuntime")
### 4.1 Binaries and packaging
- `proot` (+ loader, + talloc if required) cross-compiled with the Android NDK from the Termux proot fork sources; shipped as `jniLibs/arm64-v8a/libproot.so`, `libproot-loader.so`, (`libproot-loader32.so` not needed on arm64-only). Provide `scripts/build-native.sh` and a CI job. If you can open it, study how Acode builds/ships its proot + `axs` + `init-alpine.sh` (github.com/Acode-Foundation/Acode, `src/plugins/terminal`) and follow the same recipe, substituting Debian for Alpine.
- Manifest/Gradle: `android:extractNativeLibs="true"`, `packaging { jniLibs { useLegacyPackaging = true } }`, `abiFilters "arm64-v8a"` (+ `x86_64` only in the `debug` flavor for emulator tests), 16 KB alignment flags, AGP ≥ 8.5.1. 32-bit-only phones are unsupported → show a clear message.
- Launch via `ProcessBuilder`/PTY with `PROOT_LOADER=<nativeLibDir>/libproot-loader.so`, `PROOT_TMP_DIR=<cacheDir>/proot-tmp`, and clean env (`LD_PRELOAD` unset).

### 4.2 Rootfs
- `scripts/build-rootfs.sh` (runs in CI, `debootstrap --variant=minbase trixie` for arm64 using qemu-user-static or an arm64 runner) produces `titan-rootfs-debian-arm64-<ver>.tar.xz` + `.sha256`.
- Pre-installed (offline-ready): `bash coreutils findutils grep sed gawk less nano vim-tiny procps curl wget ca-certificates git openssh-client zip unzip tar xz-utils zstd jq tree file locales(C.UTF-8) python3 python3-pip python3-venv`, **Node.js LTS + npm** (official `node-v*-linux-arm64.tar.xz` from nodejs.org, SHA-256 verified at build time, installed to `/usr/local`), **PowerShell 7** (official `powershell-*-linux-arm64.tar.gz` from Microsoft's GitHub release, installed to `/opt/microsoft/powershell/7`, `/usr/bin/pwsh` symlink).
- Not in base (offered in Languages screen): build-essential/clang, Go, Rust, Java, Ruby, PHP, Lua, .NET, etc.
- Config baked in: `/etc/apt/apt.conf.d/99titan` with `APT::Sandbox::User "root";` (proot cannot switch users), `Acquire::Retries "3";`, no telemetry; `/etc/npmrc` with `fund=false`, `audit=false`, `update-notifier=false`, `progress=false`; `PIP_DISABLE_PIP_VERSION_CHECK=1`; PowerShell: `POWERSHELL_TELEMETRY_OPTOUT=1`, `POWERSHELL_UPDATECHECK=Off`, `DOTNET_SYSTEM_GLOBALIZATION_INVARIANT=1`, `DOTNET_CLI_TELEMETRY_OPTOUT=1`; global `DO_NOT_TRACK=1`.
- Ship the rootfs in `assets/` (or a second `install-time` asset pack for Play flavor) — expected 150–300 MB compressed; **report the real size** in the README. Large APK is acceptable (R7).

### 4.3 First-run installer (`RuntimeInstaller`)
- Onboarding step "Setting up TitanCode runtime": determinate progress (bytes extracted / total), current file, ETA, **Cancel** and **Resume**. Extraction done in Kotlin (bundled Apache commons-compress), handling symlinks (`Os.symlink`), modes (`Os.chmod`), hard links (convert to symlink/copy), and **path-traversal protection** (reject entries escaping the root).
- Extract into `rootfs/.tmp-<ver>` then atomic rename to `rootfs/debian`; write `runtime.json` (rootfs version, sha256, installedAt). Verify sha256 of the archive before extracting. Check free space first (need ≥ 2.5× archive size) and explain if not enough.
- Run `proot-selftest` after install: `echo ok`, `node -v`, `python3 -V`, `git --version`, `pwsh -NoLogo -Command '$PSVersionTable.PSVersion.ToString()'`, symlink create/read, DNS resolve of the system resolver, write/read in `/tmp` and `/workspace`. Show per-check ✅/❌ with advice.
- Upgrades: runtime version bump re-extracts only the base layer; **user data (`/workspace`, `/root`, `/home`, `/usr/local/lib/titan-user`) is preserved** (keep user-installed packs in a separate overlay dir).
- Repair button in Settings → Runtime (re-extract base, keep user data) and "Reset runtime" with typed-confirmation.

### 4.4 proot command (builder in Kotlin, unit-tested)
```
libproot.so -0 --link2symlink --kill-on-exit --sysvipc? (only if supported)
  -r <filesDir>/rootfs/debian
  -b /dev -b /proc -b /sys -b <cache>/tmp:/tmp
  -b <project-private-dir>:/workspace/<project>          # active project
  -b <private-heavy-dir>:/workspace/<project>/node_modules   # only for linked phone folders (5.3)
  -b /storage/emulated/0:/sdcard                          # only when All-files access granted
  -w /workspace/<project>
  /usr/bin/env -i HOME=/root USER=root LOGNAME=root LANG=C.UTF-8 TERM=xterm-256color COLORTERM=truecolor \
     PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/opt/microsoft/powershell/7 \
     SHELL=/usr/bin/pwsh  TITAN=1  <profile command>
```
Unit-test the builder (quoting, bind validation, no shell injection from project names).

### 4.5 System files generated at each launch (idempotent)
`/etc/resolv.conf` from Android `LinkProperties` DNS servers (fallback: none hard-coded; if no DNS found show a warning, never silently use a public resolver), `/etc/hosts`, `/etc/passwd`+`/etc/group` (root), `/etc/timezone`+`/etc/localtime` from Android time zone, `/etc/profile.d/titan.sh`, PowerShell profile `/opt/microsoft/powershell/7/profile.ps1` (section 6.4).

### 4.6 Self-healing
- If a session dies within 2 s with a proot error, retry once with `PROOT_NO_SECCOMP=1`; remember the working mode per device in `runtime.json`.
- If proot is unusable on the device ("failsafe"): open Android `/system/bin/sh` (like Acode's failsafe) with a red banner "Limited mode – Linux runtime unavailable" and a **Doctor** button. (This is the only case where the Android shell is used.)
- If `pwsh` self-test fails (needs on-device verification), the "PowerShell" profile transparently starts `bash` with the same Windows-style theme and a one-line notice; Doctor shows the pwsh error text.

### 4.7 Process lifetime
- `TerminalService`: foreground service, `specialUse`, notification "TitanCode terminal · N sessions" with actions **Open** and **Stop all**, partial wake lock while a command is running (optional setting "Keep CPU awake while running", default ON), battery-optimization exemption request flow, POST_NOTIFICATIONS request (API 33+).
- Sessions survive navigating between Codebase/Terminal/Desktop and screen-off. If Android kills the app, reopen shows "Session ended (killed by Android) — Why?" linking to the phantom-process guide.
- **Phantom-process guide** (Settings → Runtime → Keep terminal alive): detects Android version; Android 14+: step-by-step "Developer options → Disable child process restrictions"; Android 12–13: Wireless-debugging + the exact `adb shell settings put global settings_enable_monitor_phantom_procs false` command with a Copy button, plus how to verify (`settings get global settings_enable_monitor_phantom_procs` → `false`). Also battery-optimization guidance. Never claim it is fixed unless the check says so.

## 5. STORAGE AND PROJECTS (R3)
### 5.1 Default: private projects
`filesDir/workspaces/<projectId>/` bind-mounted at `/workspace/<projectName>`. Full Linux semantics (symlinks, chmod, exec, case-sensitive).

### 5.2 Select a folder from the phone
Offer both, with plain-language explanations:
1. **Import (recommended, no special permission):** Storage Access Framework picker (`ACTION_OPEN_DOCUMENT_TREE`) → recursive copy into a new private project with progress, cancel, skip-list (`node_modules`, `.git` optional), conflict rules from the naming section, and a summary (files, bytes, skipped). Also **Import files** and **Import ZIP**.
2. **Link phone folder (advanced, needs "All files access"; not available in the `play` flavor):** bind-mount the real path (e.g. `/storage/emulated/0/Projects/foo`) into `/workspace/foo`. Because this storage is `noexec` and has **no symlinks** (finding F5):
   - Transparently overlay private directories on top of heavy/exec-needing folders: `node_modules`, `.venv`, `venv`, `__pycache__`, `target`, `build`, `dist`, `.next`, `.cache`, `.gradle`, `.dart_tool` → `filesDir/overlays/<projectId>/<name>` bound over `<project>/<name>`.
   - Set `git config core.symlinks false`, `core.filemode false` for the project; set `npm_config_bin_links=false` only if the overlay is disabled.
   - Show a persistent chip "Linked folder · limited filesystem" with a **What's this?** sheet.
   - Provide **Sync back to ZIP/export** as a safe alternative.
3. **Open an existing private project**, **Create new** (Blank/ZIP/Template/`git clone` run in the real terminal).

### 5.3 Export / share
Export project as ZIP (SAF create-document), export a folder to a phone location (copy with progress), and register a **DocumentsProvider** ("TitanCode workspaces") so the Android Files app and other apps can browse/copy project files without extra permission. Implement read + write + create + delete + rename; enforce naming rules.

### 5.4 Naming rules (unchanged from v0.1.2, now also enforced for real FS operations)
Unique project names (case-insensitive); unique names inside a folder across files and folders (case-insensitive); invalid-character and reserved-name checks; conflict dialogs Replace / Keep both / Skip. A terminal-created file that violates the case-insensitive rule is flagged in the tree with a ⚠️ badge and a "Fix name" action (do not block the shell).

## 6. TERMINAL (R1, R5, R6)
### 6.1 REMOVE (delete code, UI, settings, docs, tests)
TitanShell emulator, in-app JS/Node sandbox runner and its shims, Remote PTY WebSocket backend + `server/` folder + endpoint/token settings, the "Run in app / Terminal settings" hint card, the bottom "Type shell command and press Send" bar (keep only as OPTIONAL Compose bar, OFF by default), esm.sh/CDN fetches, Pyodide/WASM language packs. List every deleted path in `CHANGELOG.md` under **Removed**.

### 6.2 UI
- One terminal system: **xterm.js** (bundled; addons: fit, webgl with canvas fallback, unicode11, web-links, search, serialize, ligatures optional). Fonts bundled locally (JetBrains Mono, Cascadia Mono, Fira Code); **no Google Fonts**.
- **Inline input:** tapping the terminal focuses it and opens the soft keyboard; characters appear at the prompt exactly like a real terminal. The terminal re-fits on keyboard show/hide (use `visualViewport` + `windowSoftInputMode=adjustResize`; debounce 50 ms; send `resize`). The cursor stays visible above the keyboard and the extra-keys row.
- **Tabs:** scrollable session tabs (name, status dot, running indicator), `+` menu: **PowerShell**, **Bash**, **Python REPL**, **Node REPL**, **New in folder…**; rename, duplicate, kill, restart, clear; long-press tab menu. Max 12 sessions (configurable).
- **Extra keys row** (configurable, scrollable, haptic): `Esc Tab Ctrl Alt Shift ← ↓ ↑ → Home End PgUp PgDn | ~ / \ - _ $ > < & * ' " { } [ ] ( ) :`. Ctrl/Alt/Shift are **sticky** (tap = next key only, double-tap = lock) and also apply to soft-keyboard characters. Optional volume-keys-as-Ctrl/Fn.
- **Selection & clipboard:** long-press to start selection with draggable handles (custom overlay like Acode's touch-selection layer), toolbar Copy / Paste / Select all / Clear / Search; bracketed paste on; confirm multi-line paste.
- **Gestures:** pinch to zoom font (8–32 px, persisted), two-finger swipe left/right = previous/next session, double-tap word select.
- **Output niceties:** clickable URLs (confirm → open in browser or in-app preview), clickable `file:line:col` paths → open in editor at that line, bell → haptic/visual flash, 10 000-line scrollback (setting), search in scrollback, "Jump to bottom" chip, session auto-scroll lock while selecting.
- **Status line above keys:** shell, cwd, exit code of last command (via prompt integration OSC 133), session CPU/mem optional.
- **Themes** (switchable per session, default = *Windows PowerShell*):
  - *Windows PowerShell* — bg `#012456`, fg `#CCCCCC`, cursor `#FFFFFF`, selection `#FFFFFF33`, ANSI from Campbell (F10).
  - *Windows Terminal (Campbell)* — bg `#0C0C0C`, fg `#CCCCCC`, ANSI from F10.
  - *Classic PowerShell* — bg `#012456`, fg `#EEEDF0`; legacy console ANSI: black `#000000`, red `#800000`, green `#008000`, yellow `#808000`, blue `#000080`, magenta `#012456`, cyan `#008080`, white `#C0C0C0`; bright black `#808080`, red `#FF0000`, green `#00FF00`, yellow `#FFFF00`, blue `#0000FF`, magenta `#FF00FF`, cyan `#00FFFF`, white `#FFFFFF`.
  - *VS Code Dark+* (existing tokens).
  - *Light*. User-defined theme import (JSON in Windows Terminal format).

### 6.3 IME hardening layer (`TitanInput`) — mandatory (F6)
Implement as a standalone, unit-tested module with an interface (`attach(term)`, `focus()`, `setModifiers()`), so Plan B (native `TerminalView`) can replace it later.
1. Textarea attributes: `autocomplete="off" autocorrect="off" autocapitalize="none" spellcheck="false" inputmode="text" enterkeyhint="send"` and `aria-label="Terminal input"`.
2. Dispatch by `InputEvent.inputType`: `insertText` → send data; `insertCompositionText` → buffer until composition ends then send the final text once; `deleteContentBackward` → `\x7f`; `insertLineBreak/insertParagraph` → `\r`; handle `deleteWordBackward`, `deleteContentForward`.
3. Keep a **phantom zero-width char (U+200B)** inside the textarea so Android long-press backspace generates repeated `deleteContentBackward`; restore it after each flush.
4. Handle `keyCode 229` flows (Gboard symbol keys without composition events) and **de-duplicate** with xterm's own `onData` (ignore `input` events within 50 ms of a handled keydown).
5. Sticky Ctrl/Alt/Shift from the extra-keys row apply to the next soft-keyboard character (`Ctrl+c` → `\x03`).
6. Evaluate Capacitor's `android.captureInput` option and a Kotlin `onCreateInputConnection` tweak (`TYPE_TEXT_FLAG_NO_SUGGESTIONS | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD`) behind a Settings toggle **"Keyboard compatibility mode"** (auto-suggested if the self-test detects duplicated/missing characters). Document results in `docs/RUNTIME.md`.
7. Hardware keyboards: full key mapping (arrows, F1–F12, Ctrl/Alt combos, Home/End/PgUp/PgDn, Esc), `Ctrl+Shift+C/V` copy/paste, `Ctrl+C` = SIGINT when no selection.
8. Test matrix to document and (where possible) run: Gboard, Samsung Keyboard, SwiftKey, HeliBoard; English + Hindi/Hinglish typing; predictive text ON; long-press backspace; emoji; paste. Mark device-only cases NOT RUN and ship `titan input-test` (a guest-side tool that echoes received bytes in hex) so the user can verify on a phone.

### 6.4 Shell profiles (all real)
- **PowerShell (default):** `pwsh -NoLogo`, `profile.ps1` provides a Windows-like experience: prompt `PS C:\TitanCode\<project>> ` (cosmetic mapping of `/workspace/<project>`; setting "Show real Linux path" switches to `PS /workspace/<project>> `), Windows-style aliases/functions `dir cls copy del move ren md rd type where.exe`-equivalents mapped to cmdlets, `PSReadLine` (history, predictive IntelliSense list view, tab completion, syntax colors using the theme), `$env:` access, `Get-Command` finds node/python/git. Pre-warm one PowerShell session after runtime ready to hide the cold start; show "Starting PowerShell…" spinner if slower than 400 ms.
- **Bash:** real bash with a colored prompt `titan@phone:/workspace/<project>$`, `bash-completion`, history file persisted.
- **Python REPL** (`python3 -q`) and **Node REPL** (`node`) quick-launch tabs.
- Prompt integration (OSC 133 / OSC 7) so the app knows cwd and last exit code.
- All sessions start in the active project's `/workspace/<project>`.

### 6.5 ▶ Run button (the only run mechanism)
Types the command into the **"Run" session** (visible, interruptible, Ctrl+C works) — no hidden runner. Mapping (editable in Settings → Run): `.js/.mjs/.cjs → node`, `.ts → node` (Node ≥ 22.18 strips types) else `npx tsx`, `.py → python3`, `.sh → bash`, `.ps1 → pwsh -File`, `.rb → ruby`, `.php → php`, `.lua → lua`, `.go → go run`, `.rs → cargo run` / `rustc`, `.java → java <file>`, `.c/.cpp → gcc/g++ compile + run`, `.sql → sqlite3`, `.html → in-app preview`, `.md → preview`, `.ipynb → show message "not supported"`. If the needed language is missing → bottom sheet "Install <language> (≈ N MB)? [Install & run]". Environment variables from Settings → Environment Variables are exported into sessions (values masked in UI, never logged).
**Ports:** servers listening on `127.0.0.1:<port>` inside proot are reachable from Android directly. Detect `http://localhost:<port>` in output → "Open preview" chip (in-app WebView or external browser).

## 7. LANGUAGE MANAGER (R2)
- UI: Settings → **Languages & Tools** (also reachable from the ▶ prompt and from `titan`): cards with emoji icon, name, installed version, size, status, **Install / Update / Remove**, progress with cancel/resume, total storage used, Wi-Fi-only toggle, search.
- Guest CLI `titan` (bash script + small Node helper), JSON mode for the UI: `titan lang list [--json]`, `titan lang install <id>[@version]`, `titan lang remove <id>`, `titan lang use <id>@<version>`, `titan doctor`, `titan mirror get|set`, `titan pack import|export`.
- Bundled `catalog.json` (versioned, sha256-checked) describing each entry: id, emoji, color, install method (`apt` | `tarball` with sha256 | `script`), approx size, check command, run template, file extensions. Entries at minimum: **Node.js (multiple versions: LTS, 20, 22, latest via nodejs.org/dist with SHASUMS256 verification)**, **npm/pnpm/yarn (corepack)**, **Python (system 3.x + `uv`-free venv/pip)**, **build-essential (gcc/g++/make/cmake)**, **clang**, **Go**, **Rust (rustup from rust-lang.org or Debian rustc/cargo)**, **Java (OpenJDK headless)**, **Ruby**, **PHP CLI**, **Lua**, **Perl**, **.NET SDK (arm64, Microsoft official script/tarball)**, **SQLite**, **PostgreSQL client**, **Redis tools**, **Git LFS**, **ffmpeg**, **ImageMagick** (OPTIONAL group), **Kotlin/Gradle** (OPTIONAL).
- `apt` installs use the official Debian mirror (configurable URL, default `deb.debian.org`); show a pre-install summary (packages, download size, disk size) and a post-install ✅ self-check (`<tool> --version`). Resolve failures with readable messages (no network, no space, hash mismatch).
- **Offline packs:** `.titanpack` (tar.zst + manifest + sha256) can be exported from an installed language and imported from phone storage (no network).
- Keep user-installed things in `/usr/local` and `/opt/titan` so a base-runtime upgrade does not delete them.

## 8. ANDROID MANIFEST / PERMISSIONS / FLAVORS
- `minSdk 26`, `targetSdk 35` (or the latest stable), `compileSdk` latest.
- Permissions: `INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`; **`sideload` flavor only:** `MANAGE_EXTERNAL_STORAGE`. `play` flavor: no all-files access (SAF import/export + DocumentsProvider only).
- `networkSecurityConfig`: cleartext allowed **only** for `localhost`/`127.0.0.1`.
- `largeHeap=true`, `windowSoftInputMode=adjustResize`, `android:hasFragileUserData` not set.
- App name **TitanCode**, `applicationId` stays the current one; logo `{t:}` (existing).
- ABI: `arm64-v8a` release; `x86_64` only in `debug` flavor for emulator tests (separate x86_64 rootfs built by CI for tests).

## 9. UI / UX REDESIGN (R4) — treat this as a design task, not decoration
### 9.1 Principles
Fast, calm, predictable; one primary action per screen; thumb-reachable controls at the bottom; every state designed (empty, loading, error, offline, no permission); no dead ends; no jargon in user-facing text (explain proot/phantom processes in simple words with a "Details" expander).
### 9.2 Design system (tokens, ship as CSS variables + a `/docs/design-system.md`)
- Spacing 4-pt grid (4/8/12/16/24/32); radii 6/10/16; elevation via borders + subtle shadow, no heavy blur; min touch target 48×48 dp; line-height 1.4 UI / 1.5 code.
- Type: UI = Inter-like system stack bundled locally (or system UI font), 14/16/20/28; code = JetBrains Mono 14.
- Color: keep VS Code Dark+ tokens for the editor; app chrome uses a refined neutral scale (`#121212 → #1E1E1E → #252526 → #2D2D2D`), accent `#007ACC`, success `#16C60C`, warning `#C19C00`, error `#E74856`; contrast ≥ 4.5:1 for text; Light theme equivalent.
- Motion: 150–220 ms ease-out, shared-element transition for project card → workspace, bottom-sheet springs; respect "Reduce motion".
- Icons: bundled Codicons + the emoji/color file-type table (kept). Haptics on tab switch, key press, destructive confirm.
### 9.3 Screens to (re)design
1. **Onboarding** (first run): Welcome → Runtime setup (progress, resumable) → Permissions explainer (notifications, battery, optional storage) → "Keep terminal alive" tip → Done. Skippable steps, never blocking the editor if runtime is still installing (terminal shows "Runtime installing…").
2. **Desktop**: large project cards (emoji/color, name, created, last opened, size, languages), search, sort, grid/list, FAB **＋ New**, quick actions (Open terminal here, Import folder, Clone). Pull-to-refresh, swipe actions (rename/delete) with undo snackbar.
3. **Project workspace**: nav bar (Codebase | Terminal) top or bottom (user choice), no layout shift when the keyboard opens, status bar with project, branch, language, exit code. Back button behavior: Terminal → Codebase → Desktop, with "Exit?" only if sessions are running.
4. **Codebase**: file-tree drawer (outline, expand/collapse, emoji icons), editor tabs with dirty dots, floating edit toolbar, command palette, find/replace, git status badges (from real `git` in the runtime, refreshed on focus).
5. **Terminal** (6.2).
6. **Languages & Tools** (7), **Runtime health/Doctor** (proot version, rootfs version, node/python/pwsh/git versions, DNS servers, free space, page size, phantom-process setting, last proot error, "Copy report"), **Settings** (Appearance, Editor, Terminal, Run, Environment Variables, Storage, Runtime, Languages, About/Licenses).
7. **Error design:** every failure shows what happened, why (plain words), and a primary fix button (Retry, Open settings, Copy details).
### 9.4 Accessibility & quality budgets
TalkBack labels on all controls (terminal exposes a live region for new output lines, throttled), font scaling to 200 % without clipping, RTL-safe, landscape + tablet split view (Codebase | Terminal), cold start to Desktop < 2.0 s on a mid-range phone, first prompt < 800 ms after runtime is ready (pre-warm), input latency < 50 ms, 60 fps scrolling, idle RAM budget documented, no ANR (all disk/proot work off the main thread), global error boundary with "Copy diagnostics".

## 10. SECURITY & PRIVACY
- No analytics, no crash upload, no remote config. Logs stay on device; Diagnostics export is manual.
- proot is **not** a security sandbox: tell users that the terminal can read the app's private data and any linked folder. Never bind sensitive Android paths (`/data/data/*` other than own) into the guest.
- Verify sha256 for rootfs, language packs and downloaded tarballs; reject path traversal in tar/zip; never run downloaded scripts without showing the user their source URL + hash.
- `.env` values masked by default in UI/outline; never printed in logs or Doctor report.
- Loopback-only listeners; random ports; no external exposure.

## 11. CI / BUILD (scripts the AI must write; you cannot run all of them in AI Studio)
- `.github/workflows/build.yml` jobs: **native** (NDK build of proot + `libtitanpty`), **rootfs** (debootstrap + Node + pwsh + checks → artifact + sha256), **web** (`npm ci && npm test && npm run build`), **apk** (cap sync, `gradlew assembleRelease` with keystore from secrets, `zipalign -c -P 16 4` check, `apksigner verify`), **release** (attach APK + rootfs + checksums).
- `scripts/build-apk.sh` (local): accepts `--artifacts <dir>` of prebuilt native/rootfs, verifies sha256, builds, signs, copies to **`apk/TitanCode-v<VERSION>.apk`**. Never overwrite older APKs.
- `.gitattributes`: track `apk/*.apk` with **Git LFS** (GitHub rejects normal files > 100 MB); document this and the alternative of attaching APKs to GitHub Releases.
- `scripts/bump-version.mjs` bumps to **0.2.0** (minor, because the runtime architecture changed; mention in the CHANGELOG). Update `VERSION`, `package.json`, Gradle `versionName/versionCode`, About screen.

## 12. TESTS (mandatory) and device self-test
Run what you can (Vitest, Playwright at 390×844 with a **FakePty** plugin mock, Kotlin JVM unit tests). Everything needing a device/emulator is **NOT RUN** unless you really ran it. Output `TEST-REPORT.md` as `ID | Area | Test | Result (PASS/FAIL/NOT RUN) | Notes`.

Also create **`scripts/device-selftest.sh`** and the guest command **`titan doctor`** (JSON + human output) so the user can run the same checks on the phone and paste the result back.

| ID | Test |
|---|---|
| T01 | RuntimeInstaller: extracts a fixture tar with symlinks/hardlinks/modes correctly |
| T02 | Tar/zip path-traversal entries rejected (`../x`, absolute paths, symlink escape) |
| T03 | Installer is atomic/resumable (kill mid-way → resume; no half-installed rootfs used) |
| T04 | proot command builder: quoting, binds, project names with spaces/unicode/`$`/`;` are safe |
| T05 | resolv.conf generation from DNS list; no hard-coded public DNS |
| T06 | PTY flow control: 50 MB output does not freeze UI (FakePty) and acks work |
| T07 | Ring buffer re-attach after WebView reload restores the last 2 MB |
| T08 | `TitanInput`: inputType dispatch table (insertText, composition, backspace, enter) |
| T09 | `TitanInput`: long-press backspace repeats with phantom char |
| T10 | `TitanInput`: no duplicate characters when keydown + input both fire |
| T11 | Sticky Ctrl/Alt/Shift behavior (tap, double-tap lock, soft-keyboard char) |
| T12 | Typing appears **inside** the terminal; no bottom input box by default |
| T13 | Compose bar toggle works and is OFF by default |
| T14 | Keyboard open/close re-fits terminal (cols/rows sent, cursor visible) |
| T15 | Tabs: create/rename/duplicate/kill/restart sessions; state kept across page switches |
| T16 | Themes: exact hex values for Windows PowerShell / Campbell / Classic / Dark+ |
| T17 | Selection handles + copy/paste + bracketed paste confirmation |
| T18 | Links: URL and `file:line:col` click handling |
| T19 | ▶ Run types into the Run session; extension→command mapping table |
| T20 | Missing language → install sheet → install → run |
| T21 | Language catalog parse + sha256 verification + mirror override |
| T22 | `.titanpack` export/import round-trip |
| T23 | Naming rules (project, file/folder, case-insensitive, file-vs-folder) on real FS operations |
| T24 | SAF import (fixture tree) with conflicts + progress + cancel |
| T25 | Linked-folder overlay mapping produces correct bind list; heavy dirs redirected |
| T26 | ZIP import/export (zip-slip, wrapper folder, empty zip) |
| T27 | DocumentsProvider CRUD + rename rules |
| T28 | Desktop: created/last-opened times, sort, search, undo delete |
| T29 | Navigation Codebase/Terminal top/bottom persists; back-button flow |
| T30 | Onboarding flow incl. resume after app kill |
| T31 | Doctor/Health screen renders all checks and "Copy report" excludes secrets |
| T32 | Phantom-process guide shows the right steps per Android version |
| T33 | Foreground service notification + Stop all |
| T34 | Environment variables masked, injected, never logged |
| T35 | `.env` / dotfile language + icon detection; Dotenv highlighting |
| T36 | File icon/emoji/color table (all rows) |
| T37 | File tree: expand/collapse/all, outline symbols, `.env` names only |
| T38 | Accessibility: TalkBack labels, 200 % font, contrast checks (axe) |
| T39 | Landscape/tablet split view |
| T40 | Removed code really gone (no TitanShell, JS sandbox, Remote PTY, `server/`, CDN refs) |
| T41 | Version consistency 0.2.0 in VERSION, package.json, Gradle, About |
| T42 | Logo assets present (adaptive + monochrome) |
| T43 | Doc files exist (ARCHITECTURE, RUNTIME, CHECKLIST, TEST-REPORT, NOTICES) |
| T50 | **[DEVICE]** Runtime installs on a real arm64 phone; self-test all ✅ |
| T51 | **[DEVICE]** `node -v`, `npm -v`, `python3 -V`, `pwsh -v`, `git --version` in the terminal |
| T52 | **[CI]** Built web bundle contains no non-allow-listed `http(s)://` host (allow: localhost, XML/SVG namespaces) |
| T53 | **[DEVICE]** `npm i @ton/ton @ton/crypto @ton/core` then `node ton-vanity.mjs` |
| T54 | **[DEVICE]** `node transactions.js` (readline + fetch + BigInt) and the `.mjs` version |
| T55 | **[DEVICE]** `pip install requests` + `python3 -c "import requests"` |
| T56 | **[DEVICE]** Install Go via Languages, `go version`, ▶ on a `.go` file |
| T57 | **[DEVICE]** Symlink + chmod + exec in a private project; `npm ci` in a linked phone folder works through overlays |
| T58 | **[DEVICE]** Phantom-process: 40 sleeping child processes survive (after guide applied) |
| T59 | **[DEVICE]** Keyboard matrix (Gboard, Samsung, SwiftKey, HeliBoard): no dup/missing chars, long-press backspace |
| T60 | **[DEVICE]** 16 KB page-size emulator boots the app, proot works |
| T61 | **[DEVICE]** APK installs on Android 8, 10, 12, 14, 15/16; app update keeps projects and runtime |
| T62 | **[DEVICE]** Offline: airplane mode, installed tools still run |

## 13. SIZE / PERFORMANCE NOTES TO IMPLEMENT
`npm` defaults for speed (no audit/fund/progress), keep `node_modules` private, `git` `core.preloadindex true`, `pip --no-cache-dir` toggle, cache dirs in private storage, `TMPDIR=/tmp` bound to cache, lazy-load languages, `strip` unneeded locales/docs in the rootfs (`/usr/share/doc`, `/usr/share/man`, locales except C.UTF-8/en/hi) to shrink size, zstd/xz max compression for the rootfs.

## 14. MILESTONES (do them in this order; commit + report after each)
- **M1** Remove old systems (6.1), add Gradle/NDK skeleton, flavors, manifest, 16 KB flags, `libtitanpty` JNI, `TitanRuntime` plugin skeleton with FakePty for web tests.
- **M2** Rootfs build script, `RuntimeInstaller`, proot builder, self-test, resolv.conf/system files, SessionManager + flow control + ring buffer, TerminalService.
- **M3** xterm UI, TitanInput IME layer, extra keys, tabs, selection, themes, shell profiles + `profile.ps1`, ▶ Run mapping.
- **M4** Projects/storage: private projects, SAF import/export, linked folders with overlays, DocumentsProvider, naming rules on real FS.
- **M5** Language Manager, `titan` CLI, catalog, offline packs, doctor.
- **M6** UI/UX redesign (9), onboarding, health/doctor screens, accessibility, animations.
- **M7** Tests (12), `TEST-REPORT.md`, `device-selftest.sh`.
- **M8** Docs, CHANGELOG, version bump to 0.2.0, CI workflow, `scripts/build-apk.sh`, `apk/TitanCode-v0.2.0.apk` (if the SDK is unavailable, say **NOT BUILT** and why, and give exact commands).

## 15. DEFINITION OF DONE + HONESTY RULES
- `CHECKLIST.md` lists **every requirement R1–R14, every section 4–9 bullet, and every test T01–T62** with: implemented files, test IDs, status `DONE | PARTIAL | NOT DONE | NOT RUN`, and a reason for anything not DONE.
- You may not mark a DEVICE test PASS. You may not state that PowerShell/Node/Python "works on the phone" — only that the code and CI are in place and which self-test will prove it.
- If something in this document conflicts with a real technical limit you discover, **do not silently change it**: document the conflict, pick the closest safe behavior, and list it under "Deviations" in `CHECKLIST.md`.
- Final answer must contain: the milestone summary, the `TEST-REPORT.md` table, the list of NOT RUN items, the exact commands for the user to build the APK and to run `titan doctor` on the phone, and the real rootfs/APK sizes.

## SOURCES USED FOR THE DESIGN
- Acode terminal (proot + Alpine + xterm.js, failsafe mode, All-files access): https://docs.acode.app/user-guide/terminal · https://deepwiki.com/Acode-Foundation/Acode/7.1-terminal-manager-and-ui
- Android 10 W^X exec restriction and workarounds: https://github.com/termux/termux-packages/wiki/Termux-and-Android-10 · https://github.com/fornwall/termux-exec · https://dev.to/ai2th/pockr-part-2-executing-binaries-on-android-3b4k
- proot works at modern targetSdk via its own loader (field report): https://github.com/IQCoreTeam/AgentNet/issues/130
- Phantom process killer and fixes: https://github.com/agnostic-apollo/Android-Docs/blob/master/en/docs/apps/processes/phantom-cached-and-empty-processes.md
- Shared storage noexec / no symlinks: https://git-annex.branchable.com/forum/Dealing_with_crippled_Android_file_system
- 16 KB page sizes: https://developer.android.com/guide/practices/page-sizes
- Foreground service types (Android 14): https://developer.android.com/develop/background-work/services/fgs/service-types
- PowerShell on Alpine is x64 only: https://learn.microsoft.com/en-us/powershell/scripting/install/install-alpine
- Windows Terminal Campbell scheme: https://learn.microsoft.com/en-us/windows/terminal/customize-settings/color-schemes
- xterm.js Android IME issues and fixes: https://github.com/xtermjs/xterm.js/issues/3600 · https://github.com/Ark0N/Codeman/pull/47
- Termux terminal libs license (Apache-2.0): https://raw.githubusercontent.com/termux/termux-app/master/LICENSE.md
