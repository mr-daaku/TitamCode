# TitanCode (v0.1.0)

VS Code–inspired mobile code editor for Android built with Kotlin, Jetpack Compose, and Material 3, paired with a companion `node-pty` WebSocket terminal server.

## Features (v0.1.0)
- **Adaptive Workbench Layout**: Bottom Activity Bar + 82% Left Drawer on phones; Desktop-style Left Activity Rail + resizable Sidebar on tablets/landscape; draggable Bottom Panel (30% / 60% / 100%) and blue Status Bar.
- **Themes**: Faithful VS Code **Dark+**, **Light+**, and **High Contrast** design tokens with bundled **JetBrains Mono**, **Fira Code**, and **IBM Plex Mono**.
- **Code Editor**: Syntax highlighting (JS/TS, Kotlin, Python, HTML, CSS, JSON, Markdown), rainbow brackets, line numbers, code folding, indent guides, minimap toggle, word wrap, autocomplete, auto-indent/auto-close, Find & Replace (regex), Go to Line, and tab management with breadcrumbs.
- **Real Terminal**: ANSI VT100/256-color/RGB terminal with 5,000-line scrollback, multi-tab & split view, pinch-to-zoom, extra-keys row (`Esc`, `Tab`, `Ctrl`, `Alt`, arrows), `PtyWebSocketBackend` (default), `LocalShellBackend` (`/system/bin/sh`, experimental), and `TermuxBridgeBackend` (v0.3.x stub).
- **Workspace & Run**: Persistent workspace FS, ZIP import/export, SAF device folder import, cross-file Search, local Source Control diff/commit, in-app HTML WebView Preview, and sandboxed JS runner piped to Output.

## Start the Companion Terminal Server
```bash
cd server
npm install
TITANCODE_TOKEN="titancode-dev-token" PORT=7070 npm start
```
On the Android emulator, connect TitanCode Settings -> PTY WebSocket Endpoint to `ws://10.0.2.2:7070`. On a physical device over LAN/Tailscale/Cloudflare Tunnel, use your `ws://` or `wss://` endpoint.

## Build & Sign the Android APK
```bash
# Debug build
./gradlew assembleDebug

# Release build (configure KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD)
./scripts/build-apk.sh
```

## Bump Version
```bash
node scripts/bump-version.mjs
```
Updates `VERSION`, `app/build.gradle.kts` (`versionCode`), and prepends an entry to `CHANGELOG.md`.
