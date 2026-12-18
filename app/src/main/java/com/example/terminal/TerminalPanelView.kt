package com.example.terminal

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.settings.TitanSettings
import com.example.settings.TitanShellProfile
import com.example.ui.theme.TitanTheme
import com.example.ui.theme.toFontFamily

data class TerminalSession(
  val id: String,
  val title: String,
  val backend: TerminalBackend,
  val buffer: AnsiTerminalBuffer = AnsiTerminalBuffer(maxScrollback = 5000),
)

private val PowerShellBlueBg = Color(0xFF012456)
private val PowerShellWhiteFg = Color(0xFFEEEDF0)

@Composable
fun TerminalPanelView(
  sessions: List<TerminalSession>,
  activeSessionId: String?,
  splitEnabled: Boolean,
  settings: TitanSettings,
  missingCommandHint: String?,
  onDismissMissingHint: () -> Unit,
  onRunInAppFromHint: () -> Unit,
  onOpenTerminalSettings: () -> Unit,
  onSelectSession: (String) -> Unit,
  onNewSession: () -> Unit,
  onCloseSession: (String) -> Unit,
  onToggleSplit: () -> Unit,
  onReconnect: (String) -> Unit,
  onToggleCommandBar: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  val clipboard = LocalClipboardManager.current
  val haptics = LocalHapticFeedback.current
  val keyboardController = LocalSoftwareKeyboardController.current
  val inputFocusRequester = remember { FocusRequester() }
  val scrollStates = remember { mutableStateMapOf<String, ScrollState>() }
  var terminalFontSize by remember(settings.fontSizeSp) {
    mutableFloatStateOf((settings.fontSizeSp - 1).coerceIn(10, 22).toFloat())
  }
  var ctrlActive by remember { mutableStateOf(false) }
  var altActive by remember { mutableStateOf(false) }
  var tabCandidates by remember { mutableStateOf<List<String>>(emptyList()) }

  val activeSession = sessions.firstOrNull { it.id == activeSessionId } ?: sessions.firstOrNull()
  val secondarySession = if (splitEnabled && sessions.size > 1) {
    sessions.firstOrNull { it.id != activeSession?.id }
  } else null

  var inputText by remember(activeSession?.id) { mutableStateOf("") }
  val titanShell = activeSession?.backend as? TitanShellBackend
  var shellProfileTick by remember(activeSession?.id) { mutableIntStateOf(0) }
  val activeProfile = remember(titanShell, shellProfileTick) { titanShell?.currentProfile() }
  val useBluePowerShell = settings.powerShellBlueTheme && activeProfile == TitanShellProfile.POWERSHELL
  val paneBg = if (useBluePowerShell) PowerShellBlueBg else tokens.bgPanel
  val paneFg = if (useBluePowerShell) PowerShellWhiteFg else tokens.fg

  Column(modifier = modifier.fillMaxSize().background(paneBg)) {
    // Terminal tab & action header
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(40.dp)
        .background(tokens.bgSidebar)
        .padding(horizontal = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        sessions.forEach { session ->
          val isSelected = session.id == activeSession?.id
          val connState by session.backend.status.collectAsState()
          val dotColor = when (connState) {
            TerminalConnectionState.CONNECTED -> tokens.ansiBrightGreen
            TerminalConnectionState.CONNECTING, TerminalConnectionState.RECONNECTING -> tokens.warning
            TerminalConnectionState.ERROR, TerminalConnectionState.DISCONNECTED -> tokens.error
          }
          Row(
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(4.dp))
              .background(if (isSelected) tokens.bgPanel else tokens.bgTabInactive)
              .border(1.dp, if (isSelected) tokens.accent else tokens.border, RoundedCornerShape(4.dp))
              .clickable { onSelectSession(session.id) }
              .padding(horizontal = 8.dp, vertical = 4.dp)
              .testTag("terminal_tab_${session.title}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dotColor))
            Text(session.title, color = if (isSelected) tokens.fgActive else tokens.fgMuted, fontSize = 11.sp)
            Text(
              text = connState.label,
              color = dotColor,
              fontSize = 9.sp,
              fontWeight = FontWeight.Medium,
            )
            if (sessions.size > 1) {
              Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Kill ${session.title}",
                tint = tokens.fgMuted,
                modifier = Modifier
                  .size(13.dp)
                  .clickable { onCloseSession(session.id) },
              )
            }
          }
        }
      }

      if (titanShell != null && activeProfile != null) {
        Box(
          modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(4.dp))
            .background(if (activeProfile == TitanShellProfile.POWERSHELL) PowerShellBlueBg else tokens.bgInput)
            .border(1.dp, tokens.accent, RoundedCornerShape(4.dp))
            .clickable {
              val next = if (activeProfile == TitanShellProfile.POWERSHELL) TitanShellProfile.BASH else TitanShellProfile.POWERSHELL
              titanShell.switchProfile(next)
              shellProfileTick++
            }
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("terminal_profile_switch"),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = activeProfile.shortLabel,
            color = if (activeProfile == TitanShellProfile.POWERSHELL) PowerShellWhiteFg else tokens.fgActive,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }

      IconButton(onClick = onNewSession, modifier = Modifier.testTag("terminal_new")) {
        Icon(Icons.Filled.Add, contentDescription = "New terminal", tint = tokens.fg, modifier = Modifier.size(18.dp))
      }
      IconButton(onClick = onToggleSplit, modifier = Modifier.testTag("terminal_split")) {
        Icon(
          Icons.Filled.Splitscreen,
          contentDescription = "Split terminal",
          tint = if (splitEnabled) tokens.accent else tokens.fgMuted,
          modifier = Modifier.size(17.dp),
        )
      }
      if (activeSession != null) {
        IconButton(onClick = { onReconnect(activeSession.id) }, modifier = Modifier.testTag("terminal_reconnect")) {
          Icon(Icons.Filled.Refresh, contentDescription = "Reconnect terminal", tint = tokens.fg, modifier = Modifier.size(17.dp))
        }
        IconButton(onClick = { activeSession.buffer.clear() }, modifier = Modifier.testTag("terminal_clear")) {
          Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear terminal", tint = tokens.fg, modifier = Modifier.size(17.dp))
        }
        IconButton(
          onClick = { clipboard.setText(AnnotatedString(activeSession.buffer.toPlainText())) },
          modifier = Modifier.testTag("terminal_copy"),
        ) {
          Icon(Icons.Filled.ContentCopy, contentDescription = "Copy terminal output", tint = tokens.fgMuted, modifier = Modifier.size(16.dp))
        }
        IconButton(
          onClick = {
            val clip = clipboard.getText()?.text ?: return@IconButton
            inputText += clip
          },
          modifier = Modifier.testTag("terminal_paste"),
        ) {
          Icon(Icons.Filled.ContentPaste, contentDescription = "Paste into terminal", tint = tokens.fgMuted, modifier = Modifier.size(16.dp))
        }
        IconButton(onClick = onToggleCommandBar, modifier = Modifier.testTag("terminal_toggle_cmdbar")) {
          Icon(
            Icons.Filled.Keyboard,
            contentDescription = "Toggle input bar",
            tint = if (settings.showTerminalCommandBar) tokens.accent else tokens.fgMuted,
            modifier = Modifier.size(16.dp),
          )
        }
      }
    }

    // Inline Hint Card for missing tools in Local /system/bin/sh mode
    if (missingCommandHint != null) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .background(tokens.bgSidebar)
          .border(1.dp, tokens.warning.copy(alpha = 0.7f))
          .padding(10.dp)
          .testTag("terminal_missing_hint_card"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = tokens.warning, modifier = Modifier.size(16.dp))
            Text(
              text = "`$missingCommandHint` is unavailable in Android /system/bin/sh.",
              color = tokens.fgActive,
              fontSize = 12.sp,
              fontWeight = FontWeight.SemiBold,
            )
          }
          Icon(
            Icons.Filled.Close,
            contentDescription = "Dismiss hint",
            tint = tokens.fgMuted,
            modifier = Modifier.size(16.dp).clickable(onClick = onDismissMissingHint),
          )
        }
        Text(
          text = "Switch to TitanShell (built-in offline), run with ▶ in-app runner, or connect a Remote PTY server.",
          color = tokens.fgMuted,
          fontSize = 11.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(4.dp))
              .background(tokens.accent)
              .clickable(onClick = onRunInAppFromHint)
              .padding(horizontal = 10.dp, vertical = 6.dp)
              .testTag("hint_run_in_app_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = tokens.fgStatusBar, modifier = Modifier.size(14.dp))
            Text("Run in app", color = tokens.fgStatusBar, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
          }
          Row(
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(4.dp))
              .background(tokens.bgInput)
              .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
              .clickable(onClick = onOpenTerminalSettings)
              .padding(horizontal = 10.dp, vertical = 6.dp)
              .testTag("hint_terminal_settings_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(Icons.Filled.Settings, contentDescription = null, tint = tokens.fg, modifier = Modifier.size(14.dp))
            Text("Terminal settings", color = tokens.fg, fontSize = 11.sp, fontWeight = FontWeight.Medium)
          }
        }
      }
    }

    HorizontalDivider(color = tokens.border, thickness = 1.dp)

    // Terminal Viewport(s) — tap anywhere focuses keyboard!
    Box(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .background(paneBg)
        .clickable {
          runCatching {
            inputFocusRequester.requestFocus()
            keyboardController?.show()
          }
        }
        .pointerInput(Unit) {
          detectTransformGestures { _, _, zoom, _ ->
            if (zoom != 1f) {
              terminalFontSize = (terminalFontSize * zoom).coerceIn(9f, 24f)
            }
          }
        },
    ) {
      if (activeSession == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text("No terminal session", color = tokens.fgMuted, fontSize = 13.sp)
        }
      } else if (secondarySession != null) {
        Row(modifier = Modifier.fillMaxSize()) {
          val s1 = scrollStates.getOrPut(activeSession.id) { ScrollState(0) }
          val s2 = scrollStates.getOrPut(secondarySession.id) { ScrollState(0) }
          TerminalPaneCanvas(
            session = activeSession,
            scrollState = s1,
            fontSizeSp = terminalFontSize,
            settings = settings,
            bgColor = paneBg,
            fgColor = paneFg,
            modifier = Modifier.weight(1f).fillMaxHeight(),
          )
          Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(tokens.border))
          TerminalPaneCanvas(
            session = secondarySession,
            scrollState = s2,
            fontSizeSp = terminalFontSize,
            settings = settings,
            bgColor = paneBg,
            fgColor = paneFg,
            modifier = Modifier.weight(1f).fillMaxHeight(),
          )
        }
      } else {
        val s1 = scrollStates.getOrPut(activeSession.id) { ScrollState(0) }
        TerminalPaneCanvas(
          session = activeSession,
          scrollState = s1,
          fontSizeSp = terminalFontSize,
          settings = settings,
          bgColor = paneBg,
          fgColor = paneFg,
          modifier = Modifier.fillMaxSize(),
        )
      }
    }

    // Tab-completion suggestion strip when multiple matches exist
    if (tabCandidates.isNotEmpty()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(tokens.bgSidebar)
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        tabCandidates.forEach { candidate ->
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(4.dp))
              .background(tokens.bgInput)
              .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
              .clickable {
                val lastSpace = inputText.lastIndexOf(' ')
                inputText = if (lastSpace == -1) candidate else inputText.substring(0, lastSpace + 1) + candidate
                tabCandidates = emptyList()
              }
              .padding(horizontal = 8.dp, vertical = 4.dp),
          ) {
            Text(candidate, color = tokens.tokFunction, fontSize = 11.sp, fontFamily = settings.fontFamily.toFontFamily())
          }
        }
      }
    }

    HorizontalDivider(color = tokens.border, thickness = 1.dp)

    // Expanded Extra-Keys Row: Esc, Tab, Ctrl, Alt, ↑ ↓ ← →, |, ~, /, \, -, $, >, &, Home, End, PgUp, PgDn
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .background(tokens.bgSidebar)
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 6.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      ExtraKeyButton("Esc", active = false) {
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        activeSession?.backend?.write("\u001b")
      }
      ExtraKeyButton("Tab", active = false) {
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (titanShell != null) {
          val (completed, list) = titanShell.tabComplete(inputText)
          inputText = completed
          tabCandidates = list
        } else {
          activeSession?.backend?.write("\t")
        }
      }
      ExtraKeyButton("Ctrl", active = ctrlActive) {
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        ctrlActive = !ctrlActive
      }
      ExtraKeyButton("Alt", active = altActive) {
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        altActive = !altActive
      }
      ExtraKeyButton("↑", active = false) {
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (titanShell != null) {
          titanShell.navigateHistory(-1)?.let { inputText = it }
        } else {
          activeSession?.backend?.write("\u001b[A")
        }
      }
      ExtraKeyButton("↓", active = false) {
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (titanShell != null) {
          titanShell.navigateHistory(+1)?.let { inputText = it }
        } else {
          activeSession?.backend?.write("\u001b[B")
        }
      }
      ExtraKeyButton("←", active = false) { activeSession?.backend?.write("\u001b[D") }
      ExtraKeyButton("→", active = false) { activeSession?.backend?.write("\u001b[C") }

      listOf("|", "~", "/", "\\", "-", "$", ">", "&").forEach { ch ->
        ExtraKeyButton(ch, active = false) {
          if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          if (settings.showTerminalCommandBar) {
            inputText += ch
          } else {
            activeSession?.backend?.write(ch)
          }
        }
      }

      listOf("Home" to "\u001b[H", "End" to "\u001b[F", "PgUp" to "\u001b[5~", "PgDn" to "\u001b[6~").forEach { (label, seq) ->
        ExtraKeyButton(label, active = false) {
          activeSession?.backend?.write(seq)
        }
      }
    }

    // Input bar (optional compact visibility, still focusable when user taps terminal)
    if (activeSession != null && settings.showTerminalCommandBar) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(if (useBluePowerShell) PowerShellBlueBg.copy(alpha = 0.9f) else tokens.bgEditor)
          .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = if (activeProfile == TitanShellProfile.POWERSHELL) "PS>" else "$",
          color = if (activeProfile == TitanShellProfile.POWERSHELL) Color(0xFFF5F543) else tokens.ansiBrightGreen,
          fontFamily = settings.fontFamily.toFontFamily(),
          fontSize = 13.sp,
          fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f)) {
          if (inputText.isEmpty()) {
            Text(
              text = if (ctrlActive) "Ctrl+<key> active (c, l, d)" else "Tap terminal or type command…",
              color = if (useBluePowerShell) PowerShellWhiteFg.copy(alpha = 0.6f) else tokens.fgMuted,
              fontSize = 12.sp,
            )
          }
          BasicTextField(
            value = inputText,
            onValueChange = { next ->
              tabCandidates = emptyList()
              if (ctrlActive && next.length == 1) {
                val ch = next[0].uppercaseChar()
                if (ch in 'A'..'Z') {
                  val ctrlChar = (ch.code - 'A'.code + 1).toChar().toString()
                  activeSession.backend.write(ctrlChar)
                  ctrlActive = false
                  inputText = ""
                  return@BasicTextField
                }
              }
              if (altActive && next.length == 1) {
                activeSession.backend.write("\u001b${next}")
                altActive = false
                inputText = ""
                return@BasicTextField
              }
              inputText = next
            },
            singleLine = true,
            cursorBrush = SolidColor(tokens.accent),
            textStyle = TextStyle(
              color = paneFg,
              fontFamily = settings.fontFamily.toFontFamily(),
              fontSize = 13.sp,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(
              onSend = {
                activeSession.backend.write(inputText + "\r")
                inputText = ""
                tabCandidates = emptyList()
              }
            ),
            modifier = Modifier
              .fillMaxWidth()
              .focusRequester(inputFocusRequester)
              .testTag("terminal_input"),
          )
        }
        IconButton(
          onClick = {
            activeSession.backend.write(inputText + "\r")
            inputText = ""
            tabCandidates = emptyList()
          },
          modifier = Modifier.testTag("terminal_send"),
        ) {
          Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send command", tint = tokens.accent, modifier = Modifier.size(18.dp))
        }
      }
    } else if (activeSession != null) {
      // Hidden input target so tap-anywhere-on-terminal still brings up soft keyboard cleanly
      BasicTextField(
        value = inputText,
        onValueChange = { next ->
          if (next.endsWith("\n")) {
            activeSession.backend.write(next.dropLast(1) + "\r")
            inputText = ""
          } else {
            inputText = next
          }
        },
        modifier = Modifier
          .size(1.dp)
          .focusRequester(inputFocusRequester)
          .testTag("terminal_input"),
      )
    }
  }
}

@Composable
private fun TerminalPaneCanvas(
  session: TerminalSession,
  scrollState: ScrollState,
  fontSizeSp: Float,
  settings: TitanSettings,
  bgColor: Color,
  fgColor: Color,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  var renderTick by remember(session.id) { mutableIntStateOf(0) }

  LaunchedEffect(session.id) {
    session.backend.outputFlow.collect { chunk ->
      session.buffer.append(chunk)
      renderTick++
    }
  }

  LaunchedEffect(renderTick) {
    if (renderTick > 0) {
      scrollState.scrollTo(scrollState.maxValue)
    }
  }

  val renderedText = remember(renderTick, tokens) {
    session.buffer.toAnnotatedString(tokens)
  }

  SelectionContainer {
    Box(
      modifier = modifier
        .background(bgColor)
        .verticalScroll(scrollState)
        .padding(8.dp),
    ) {
      Text(
        text = renderedText,
        fontFamily = settings.fontFamily.toFontFamily(),
        fontSize = fontSizeSp.sp,
        lineHeight = (fontSizeSp * 1.35f).sp,
        color = fgColor,
      )
    }
  }
}

@Composable
private fun ExtraKeyButton(label: String, active: Boolean, onClick: () -> Unit) {
  val tokens = TitanTheme.tokens
  Box(
    modifier = Modifier
      .minimumInteractiveComponentSize()
      .clip(RoundedCornerShape(4.dp))
      .background(if (active) tokens.accent else tokens.bgInput)
      .border(1.dp, if (active) tokens.accent else tokens.border, RoundedCornerShape(4.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 6.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      color = if (active) tokens.fgStatusBar else tokens.fg,
      fontSize = 12.sp,
      fontWeight = FontWeight.Medium,
    )
  }
}
