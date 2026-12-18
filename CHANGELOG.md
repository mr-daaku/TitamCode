# Changelog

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
