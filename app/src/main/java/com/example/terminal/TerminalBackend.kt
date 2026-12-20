package com.example.terminal

/**
 * Single terminal connection state enum for real proot/PTY sessions (R5).
 * Removed: PtyWebSocketBackend, LocalShellBackend experimental shims, TermuxBridgeBackend, TitanShell.
 */
enum class TerminalConnectionState(val label: String) {
  STARTING("Starting"),
  CONNECTED("Running"),
  FAILSAFE("Limited mode"),
  EXITED("Exited"),
  KILLED("Killed"),
}
