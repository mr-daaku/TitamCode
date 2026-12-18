package com.example.settings

import com.example.ui.theme.CodeFontId
import com.example.ui.theme.TitanThemeId

enum class TerminalBackendType(val label: String, val badge: String) {
  PTY_WEBSOCKET("PTY WebSocket", "Default v0.1.0"),
  LOCAL_SHELL("Local Shell (/system/bin/sh)", "Experimental"),
  TERMUX_BRIDGE("Termux Bridge", "v0.3.x Stub"),
}

data class TitanSettings(
  val themeId: TitanThemeId = TitanThemeId.DARK_PLUS,
  val fontSizeSp: Int = 14,
  val fontFamily: CodeFontId = CodeFontId.JETBRAINS_MONO,
  val tabSize: Int = 2,
  val wordWrap: Boolean = false,
  val minimapEnabled: Boolean = false,
  val autoSave: Boolean = true,
  val hapticFeedback: Boolean = true,
  val terminalBackend: TerminalBackendType = TerminalBackendType.PTY_WEBSOCKET,
  val terminalWsUrl: String = "ws://10.0.2.2:7070",
  val terminalToken: String = "titancode-dev-token",
)
