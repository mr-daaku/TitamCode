package com.example.terminal

import androidx.compose.ui.graphics.Color
import org.json.JSONObject

/**
 * Exact terminal color schemes required by Section 6.2 & Finding F10 (T16).
 */
enum class TerminalThemeId(val displayName: String) {
  WINDOWS_POWERSHELL("Windows PowerShell"),
  CAMPBELL("Windows Terminal (Campbell)"),
  CLASSIC_POWERSHELL("Classic PowerShell"),
  DARK_PLUS("VS Code Dark+"),
  LIGHT("Light"),
}

data class TerminalColorScheme(
  val id: String,
  val name: String,
  val background: Color,
  val foreground: Color,
  val cursor: Color,
  val selectionBackground: Color,
  val black: Color,
  val red: Color,
  val green: Color,
  val yellow: Color,
  val blue: Color,
  val purple: Color,
  val cyan: Color,
  val white: Color,
  val brightBlack: Color,
  val brightRed: Color,
  val brightGreen: Color,
  val brightYellow: Color,
  val brightBlue: Color,
  val brightPurple: Color,
  val brightCyan: Color,
  val brightWhite: Color,
) {
  fun ansiPalette(): List<Color> = listOf(
    black, red, green, yellow, blue, purple, cyan, white,
    brightBlack, brightRed, brightGreen, brightYellow, brightBlue, brightPurple, brightCyan, brightWhite,
  )
}

object TerminalThemes {
  // Finding F10: Windows Terminal "Campbell" exact ANSI values
  val Campbell = TerminalColorScheme(
    id = TerminalThemeId.CAMPBELL.name,
    name = "Windows Terminal (Campbell)",
    background = Color(0xFF0C0C0C),
    foreground = Color(0xFFCCCCCC),
    cursor = Color(0xFFFFFFFF),
    selectionBackground = Color(0x33FFFFFF),
    black = Color(0xFF0C0C0C),
    red = Color(0xFFC50F1F),
    green = Color(0xFF13A10E),
    yellow = Color(0xFFC19C00),
    blue = Color(0xFF0037DA),
    purple = Color(0xFF881798),
    cyan = Color(0xFF3A96DD),
    white = Color(0xFFCCCCCC),
    brightBlack = Color(0xFF767676),
    brightRed = Color(0xFFE74856),
    brightGreen = Color(0xFF16C60C),
    brightYellow = Color(0xFFF9F1A5),
    brightBlue = Color(0xFF3B78FF),
    brightPurple = Color(0xFFB4009E),
    brightCyan = Color(0xFF61D6D6),
    brightWhite = Color(0xFFF2F2F2),
  )

  // Default: Windows PowerShell blue bg + Campbell ANSI (Section 6.2)
  val WindowsPowerShell = Campbell.copy(
    id = TerminalThemeId.WINDOWS_POWERSHELL.name,
    name = "Windows PowerShell",
    background = Color(0xFF012456),
    foreground = Color(0xFFCCCCCC),
    cursor = Color(0xFFFFFFFF),
    selectionBackground = Color(0x33FFFFFF),
  )

  // Legacy Windows console colors (Section 6.2)
  val ClassicPowerShell = TerminalColorScheme(
    id = TerminalThemeId.CLASSIC_POWERSHELL.name,
    name = "Classic PowerShell",
    background = Color(0xFF012456),
    foreground = Color(0xFFEEEDF0),
    cursor = Color(0xFFFFFFFF),
    selectionBackground = Color(0x33FFFFFF),
    black = Color(0xFF000000),
    red = Color(0xFF800000),
    green = Color(0xFF008000),
    yellow = Color(0xFF808000),
    blue = Color(0xFF000080),
    purple = Color(0xFF012456),
    cyan = Color(0xFF008080),
    white = Color(0xFFC0C0C0),
    brightBlack = Color(0xFF808080),
    brightRed = Color(0xFFFF0000),
    brightGreen = Color(0xFF00FF00),
    brightYellow = Color(0xFFFFFF00),
    brightBlue = Color(0xFF0000FF),
    brightPurple = Color(0xFFFF00FF),
    brightCyan = Color(0xFF00FFFF),
    brightWhite = Color(0xFFFFFFFF),
  )

  val DarkPlus = TerminalColorScheme(
    id = TerminalThemeId.DARK_PLUS.name,
    name = "VS Code Dark+",
    background = Color(0xFF1E1E1E),
    foreground = Color(0xFFD4D4D4),
    cursor = Color(0xFFAEAFAD),
    selectionBackground = Color(0x66264F78),
    black = Color(0xFF000000),
    red = Color(0xFFCD3131),
    green = Color(0xFF0DBC79),
    yellow = Color(0xFFE5E510),
    blue = Color(0xFF2472C8),
    purple = Color(0xFFBC3FBC),
    cyan = Color(0xFF11A8CD),
    white = Color(0xFFE5E5E5),
    brightBlack = Color(0xFF666666),
    brightRed = Color(0xFFF14C4C),
    brightGreen = Color(0xFF23D18B),
    brightYellow = Color(0xFFF5F543),
    brightBlue = Color(0xFF3B8EEA),
    brightPurple = Color(0xFFD670D6),
    brightCyan = Color(0xFF29B8DB),
    brightWhite = Color(0xFFE5E5E5),
  )

  val Light = TerminalColorScheme(
    id = TerminalThemeId.LIGHT.name,
    name = "Light",
    background = Color(0xFFFFFFFF),
    foreground = Color(0xFF1E1E1E),
    cursor = Color(0xFF007ACC),
    selectionBackground = Color(0x55ADD6FF),
    black = Color(0xFF000000),
    red = Color(0xFFCD3131),
    green = Color(0xFF008000),
    yellow = Color(0xFF949800),
    blue = Color(0xFF0451A5),
    purple = Color(0xFFBC05BC),
    cyan = Color(0xFF0598BC),
    white = Color(0xFF555555),
    brightBlack = Color(0xFF666666),
    brightRed = Color(0xFFCD3131),
    brightGreen = Color(0xFF14CE14),
    brightYellow = Color(0xFFB5BA00),
    brightBlue = Color(0xFF0451A5),
    brightPurple = Color(0xFFBC05BC),
    brightCyan = Color(0xFF0598BC),
    brightWhite = Color(0xFF1E1E1E),
  )

  fun byId(id: TerminalThemeId): TerminalColorScheme = when (id) {
    TerminalThemeId.WINDOWS_POWERSHELL -> WindowsPowerShell
    TerminalThemeId.CAMPBELL -> Campbell
    TerminalThemeId.CLASSIC_POWERSHELL -> ClassicPowerShell
    TerminalThemeId.DARK_PLUS -> DarkPlus
    TerminalThemeId.LIGHT -> Light
  }

  /**
   * Parses a Windows Terminal JSON color scheme object into a TerminalColorScheme (Section 6.2).
   */
  fun parseWindowsTerminalJson(rawJson: String): Result<TerminalColorScheme> = runCatching {
    val obj = JSONObject(rawJson)
    fun hex(key: String, fallback: Color): Color {
      val s = obj.optString(key, "").trim()
      if (s.isEmpty()) return fallback
      val clean = s.removePrefix("#")
      val parsed = when (clean.length) {
        6 -> (0xFF000000L or clean.toLong(16))
        8 -> {
          // Windows Terminal uses #RRGGBBAA or #AARRGGBB; treat standard CSS #RRGGBB primarily
          clean.toLong(16)
        }
        else -> return fallback
      }
      return Color(parsed)
    }
    val name = obj.optString("name", "Custom Theme").ifBlank { "Custom Theme" }
    TerminalColorScheme(
      id = "custom_" + name.lowercase().replace(Regex("[^a-z0-9]+"), "_"),
      name = name,
      background = hex("background", Campbell.background),
      foreground = hex("foreground", Campbell.foreground),
      cursor = hex("cursorColor", Campbell.cursor),
      selectionBackground = hex("selectionBackground", Campbell.selectionBackground),
      black = hex("black", Campbell.black),
      red = hex("red", Campbell.red),
      green = hex("green", Campbell.green),
      yellow = hex("yellow", Campbell.yellow),
      blue = hex("blue", Campbell.blue),
      purple = hex("purple", Campbell.purple),
      cyan = hex("cyan", Campbell.cyan),
      white = hex("white", Campbell.white),
      brightBlack = hex("brightBlack", Campbell.brightBlack),
      brightRed = hex("brightRed", Campbell.brightRed),
      brightGreen = hex("brightGreen", Campbell.brightGreen),
      brightYellow = hex("brightYellow", Campbell.brightYellow),
      brightBlue = hex("brightBlue", Campbell.brightBlue),
      brightPurple = hex("brightPurple", Campbell.brightPurple),
      brightCyan = hex("brightCyan", Campbell.brightCyan),
      brightWhite = hex("brightWhite", Campbell.brightWhite),
    )
  }
}
