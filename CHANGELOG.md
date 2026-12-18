# Changelog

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
