package com.example.settings

import com.example.runtime.GuestShellProfile
import com.example.terminal.TerminalThemeId
import com.example.ui.theme.CodeFontId
import com.example.ui.theme.TitanThemeId

enum class WorkspaceNavPosition(val label: String) {
  BOTTOM("Bottom"),
  TOP("Top"),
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
  val defaultShellProfile: GuestShellProfile = GuestShellProfile.POWERSHELL,
  val terminalThemeId: TerminalThemeId = TerminalThemeId.CAMPBELL,
  val terminalFontSizeSp: Int = 13,
  val terminalScrollback: Int = 10_000,
  val showComposeBar: Boolean = false,
  val keyboardCompatMode: Boolean = false,
  val showRealLinuxPath: Boolean = false,
  val keepCpuAwake: Boolean = true,
  val volumeKeysAsCtrl: Boolean = false,
  val reduceMotion: Boolean = false,
  val onboardingCompleted: Boolean = false,
  val workspaceNavPosition: WorkspaceNavPosition = WorkspaceNavPosition.BOTTOM,
  val swipeWorkspaceTabs: Boolean = true,
  val landscapeSplitView: Boolean = true,
  val downloadPacksWifiOnly: Boolean = false,
  val packageMirrorUrl: String = "http://deb.debian.org/debian",
  val pipNoCacheDir: Boolean = true,
  val customRunMappings: Map<String, String> = emptyMap(),
  val envVars: Map<String, String> = emptyMap(),
)
