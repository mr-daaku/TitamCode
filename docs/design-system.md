# TitanCode v0.2.0 — Design System

## Design Philosophy
TitanCode mirrors VS Code's spatial clarity and developer-tool density while respecting Android mobile ergonomics:
- Generous **8 dp spacing grid**
- Minimum **48 × 48 dp touch targets** on every interactive control
- High-contrast monospace surfaces for both editor and terminal
- Edge-to-edge layout (`enableEdgeToEdge()` + safe `WindowInsets`)

## Brand Identity
- Primary mark: **`{t:}`** custom monospace logo icon (`ic_launcher_foreground.xml`, `apk/titancode-icon-512.png`).
- App Name: **`TitanCode`** (kept synchronized in `metadata.json`, `settings.gradle.kts`, and `res/values/strings.xml`).

## Terminal Color Schemes (`terminal/TerminalThemes.kt`)

### Campbell (Default)
| Token | Hex |
|---|---|
| Background | `#0C0C0C` |
| Foreground | `#CCCCCC` |
| Cursor / Selection | `#FFFFFF` / `#FFFFFF` |
| Black / Bright Black | `#0C0C0C` / `#767676` |
| Red / Bright Red | `#C50F1F` / `#E74856` |
| Green / Bright Green | `#13A10E` / `#16C60C` |
| Yellow / Bright Yellow | `#C19C00` / `#F9F1A5` |
| Blue / Bright Blue | `#0037DA` / `#3B78FF` |
| Purple / Bright Purple | `#881798` / `#B4009E` |
| Cyan / Bright Cyan | `#3A96DD` / `#61D6D6` |
| White / Bright White | `#CCCCCC` / `#F2F2F2` |

### Windows PowerShell & Classic PowerShell
| Token | Windows PowerShell | Classic PowerShell |
|---|---|---|
| Background | `#012456` | `#012456` |
| Foreground | `#CCCCCC` | `#EEEDF0` |
| Bright White | `#F2F2F2` | `#FFFFFF` |

### Dark+ & Light
| Token | Dark+ | Light |
|---|---|---|
| Background | `#1E1E1E` | `#FFFFFF` |
| Foreground | `#D4D4D4` | `#1E1E1E` |
| Accent / Blue | `#569CD6` | `#005FB8` |

Users can also import custom Windows Terminal JSON color schemes via **Settings → Import Theme JSON** (`TerminalThemes.parseWindowsTerminalJson()`).

## Typography
Bundled locally in `app/src/main/res/font/` (no runtime font downloads or Google Fonts CDNs):
- **JetBrains Mono** (`CodeFontId.JETBRAINS_MONO`)
- **Fira Code** (`CodeFontId.FIRA_CODE`)
- **IBM Plex Mono** (`CodeFontId.IBM_PLEX_MONO`)

## Inline Terminal UX
- **Single terminal pane** directly connected to the live PTY.
- **No forced input box**: typing happens directly into the terminal via the `TitanInput` layer; an optional Compose input bar exists under Settings (`showComposeBar`, **OFF by default**).
- **Sticky modifier bar**: `Esc`, `Tab`, `Ctrl`, `Alt`, `Shift`, arrows, `|`, `~`, `/`, `-`, `Paste` with 48 dp touch heights and clear latched/locked states.
- **Jump-to-bottom chip**: appears when scrolled above the bottom of scrollback.
- **Shell profile badge**: clearly shows `PWSH` or `BASH`, live session tabs, split/kill/clear controls, and honest "Runtime Not Bundled" card when artifacts are missing.

## File Explorer Visual Language
- Filename-first icon & color badges (`.env` 🔐 `#ECD53F`, `.gitignore` 🙈 `#F54D27`, etc.)
- `.env` secret masking toggle (values masked by default; symbol outline shows key names only)
- Case-insensitive sibling name collision warning badge (`⚠️`) with one-tap **Fix name**
- Linked-folder indicator chip on Desktop cards when mounted via SAF/overlay

## Accessibility
- All icons and buttons carry descriptive `contentDescription` strings.
- Primary interactive controls carry `Modifier.testTag("...")`.
- `Reduce motion` setting disables non-essential animations.
- Full Back navigation hierarchy: overlays/dialogs → Terminal tab → Codebase tab → Desktop home.
