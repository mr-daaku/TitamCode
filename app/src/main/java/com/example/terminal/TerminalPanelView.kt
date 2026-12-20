package com.example.terminal

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.runtime.GuestShellProfile
import com.example.runtime.ManagedPtySession
import com.example.runtime.PtyOutputChunk
import com.example.runtime.SessionStatus
import com.example.settings.TitanSettings
import com.example.ui.theme.TitanTheme
import com.example.ui.theme.toFontFamily
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

/**
 * Single real inline terminal UI for TitanCode v0.2.0 (R1, R5, R6, Section 6.2 & 6.3).
 * - Typing appears directly inside the terminal at the prompt (NO bottom input box by default).
 * - Optional "Compose bar" toggle (OFF by default) for long pastes.
 * - Powered by TitanInput IME hardening layer (phantom U+200B, dedup, sticky Ctrl/Alt/Shift).
 * - Exact Windows PowerShell / Campbell / Classic PowerShell / Dark+ / Light themes.
 * - Status line (shell, cwd, last exit code via OSC 7/133), scrollback search, clickable URLs & file:line:col.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TerminalPanelView(
  sessions: List<ManagedPtySession>,
  activeSessionId: String?,
  outputEvents: SharedFlow<PtyOutputChunk>,
  settings: TitanSettings,
  onSelectSession: (String) -> Unit,
  onNewSession: (GuestShellProfile) -> Unit,
  onRenameSession: (String, String) -> Unit,
  onDuplicateSession: (String) -> Unit,
  onRestartSession: (String) -> Unit,
  onKillSession: (String) -> Unit,
  onResize: (cols: Int, rows: Int) -> Unit,
  onFontSizeChanged: (Int) -> Unit,
  onOpenDoctor: () -> Unit,
  onOpenUrl: (String) -> Unit,
  onOpenFileLine: (path: String, line: Int) -> Unit,
  onToggleComposeBar: () -> Unit,
  onChangeTerminalTheme: (TerminalThemeId) -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  val clipboard = LocalClipboardManager.current
  val haptics = LocalHapticFeedback.current
  val keyboardController = LocalSoftwareKeyboardController.current
  val density = LocalDensity.current
  val coroutineScope = rememberCoroutineScope()
  val focusRequester = remember { FocusRequester() }

  val scheme = remember(settings.terminalThemeId) { TerminalThemes.byId(settings.terminalThemeId) }
  var fontSizeSp by remember(settings.terminalFontSizeSp) {
    mutableFloatStateOf(settings.terminalFontSizeSp.coerceIn(8, 32).toFloat())
  }
  val buffers = remember { mutableStateMapOf<String, AnsiTerminalBuffer>() }
  val scrollStates = remember { mutableStateMapOf<String, ScrollState>() }
  var renderTick by remember { mutableIntStateOf(0) }

  // TitanInput IME hardening layer (F6, Section 6.3)
  val titanInput = remember { TitanInput() }
  var modifiers by remember { mutableStateOf(TerminalModifiers()) }
  var composeText by remember { mutableStateOf("") }
  var hiddenFieldValue by remember { mutableStateOf(TitanInput.PHANTOM_CHAR) }
  var newMenuOpen by remember { mutableStateOf(false) }
  var themeMenuOpen by remember { mutableStateOf(false) }
  var searchOpen by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }
  var renameTarget by remember { mutableStateOf<ManagedPtySession?>(null) }
  var renameText by remember { mutableStateOf("") }
  var tabMenuSessionId by remember { mutableStateOf<String?>(null) }
  var pendingMultilinePaste by remember { mutableStateOf<String?>(null) }
  var detectedLinks by remember { mutableStateOf<List<RunCommandMapper.DetectedOutputLink>>(emptyList()) }
  var lastCtrlTapMs by remember { mutableStateOf(0L) }
  var lastAltTapMs by remember { mutableStateOf(0L) }
  var lastShiftTapMs by remember { mutableStateOf(0L) }

  val activeSession = sessions.firstOrNull { it.id == activeSessionId } ?: sessions.firstOrNull()
  val activeStatus by (activeSession?.statusFlow?.collectAsState() ?: remember { mutableStateOf(SessionStatus.EXITED) })
  val activeCwd by (activeSession?.cwdFlow?.collectAsState() ?: remember { mutableStateOf("/workspace") })
  val activeExitCode by (activeSession?.lastExitCodeFlow?.collectAsState() ?: remember { mutableStateOf<Int?>(null) })
  val failsafeReason by (activeSession?.failsafeReasonFlow?.collectAsState() ?: remember { mutableStateOf<String?>(null) })
  val pwshNotice by (activeSession?.pwshFallbackNoticeFlow?.collectAsState() ?: remember { mutableStateOf<String?>(null) })

  // Re-attach buffers from ringBuffer on session creation/reload (T07)
  LaunchedEffect(sessions.map { it.id }) {
    sessions.forEach { s ->
      if (s.id !in buffers) {
        val buf = AnsiTerminalBuffer(
          maxScrollback = settings.terminalScrollback,
          onBell = {
            if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
          },
        )
        val snap = s.ringBuffer.snapshotUtf8()
        if (snap.isNotEmpty()) buf.append(snap)
        buffers[s.id] = buf
      }
      if (s.id !in scrollStates) scrollStates[s.id] = ScrollState(0)
    }
  }

  // Pump coalesced PTY chunks + send flow-control acks (Section 3, T06)
  LaunchedEffect(outputEvents) {
    outputEvents.collect { chunk ->
      val buf = buffers.getOrPut(chunk.sessionId) { AnsiTerminalBuffer(settings.terminalScrollback) }
      buf.append(chunk.text)
      sessions.firstOrNull { it.id == chunk.sessionId }?.let { s ->
        if (chunk.seq > 0L) s.ack(chunk.seq)
      }
      if (chunk.sessionId == activeSession?.id) {
        val links = RunCommandMapper.extractLinks(chunk.text)
        if (links.isNotEmpty()) detectedLinks = (links + detectedLinks).distinctBy { it.text }.take(4)
      }
      renderTick++
    }
  }

  // Bind TitanInput emitter to active session
  LaunchedEffect(activeSession?.id) {
    titanInput.attach(
      onEmitBytes = { bytes -> activeSession?.writeText(bytes) },
      onModifiersChanged = { modifiers = it },
    )
    titanInput.resetBackingBuffer()
    hiddenFieldValue = TitanInput.PHANTOM_CHAR
  }

  val activeBuffer = activeSession?.let { buffers[it.id] }
  val activeScroll = activeSession?.let { scrollStates[it.id] }

  LaunchedEffect(renderTick, activeSession?.id) {
    if (activeScroll != null && renderTick > 0) {
      activeScroll.scrollTo(activeScroll.maxValue)
    }
  }

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(scheme.background)
      .testTag("real_terminal_panel"),
  ) {
    // 1. Scrollable Session Tabs Header
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(44.dp)
        .background(tokens.bgSidebar)
        .padding(horizontal = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = Modifier
          .weight(1f)
          .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        sessions.forEach { session ->
          val isSelected = session.id == activeSession?.id
          val status by session.statusFlow.collectAsState()
          val dotColor = when (status) {
            SessionStatus.RUNNING -> Color(0xFF16C60C)
            SessionStatus.STARTING -> Color(0xFFC19C00)
            SessionStatus.FAILSAFE -> Color(0xFFE74856)
            SessionStatus.KILLED -> Color(0xFFE74856)
            SessionStatus.EXITED -> tokens.fgMuted
          }
          Box {
            Row(
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(6.dp))
                .background(if (isSelected) scheme.background else tokens.bgTabInactive)
                .border(1.dp, if (isSelected) tokens.accent else tokens.border, RoundedCornerShape(6.dp))
                .combinedClickable(
                  onClick = { onSelectSession(session.id) },
                  onLongClick = { tabMenuSessionId = session.id },
                )
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("terminal_tab_${session.title}"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dotColor))
              Text(
                text = session.title,
                color = if (isSelected) Color.White else tokens.fg,
                fontSize = 11.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (sessions.size > 1) {
                Icon(
                  imageVector = Icons.Filled.Close,
                  contentDescription = "Kill ${session.title}",
                  tint = tokens.fgMuted,
                  modifier = Modifier
                    .size(14.dp)
                    .clickable { onKillSession(session.id) },
                )
              }
            }
            DropdownMenu(
              expanded = tabMenuSessionId == session.id,
              onDismissRequest = { tabMenuSessionId = null },
            ) {
              DropdownMenuItem(text = { Text("Rename") }, onClick = {
                tabMenuSessionId = null
                renameText = session.title
                renameTarget = session
              })
              DropdownMenuItem(text = { Text("Duplicate") }, onClick = {
                tabMenuSessionId = null
                onDuplicateSession(session.id)
              })
              DropdownMenuItem(text = { Text("Restart") }, onClick = {
                tabMenuSessionId = null
                buffers[session.id]?.clear()
                onRestartSession(session.id)
              })
              DropdownMenuItem(text = { Text("Clear buffer") }, onClick = {
                tabMenuSessionId = null
                session.ringBuffer.clear()
                buffers[session.id]?.clear()
                renderTick++
              })
              DropdownMenuItem(text = { Text("Kill session", color = tokens.error) }, onClick = {
                tabMenuSessionId = null
                onKillSession(session.id)
              })
            }
          }
        }
      }

      // New Session Profile Menu
      Box {
        IconButton(onClick = { newMenuOpen = true }, modifier = Modifier.testTag("terminal_new")) {
          Icon(Icons.Filled.Add, contentDescription = "New terminal session", tint = tokens.fgActive, modifier = Modifier.size(19.dp))
        }
        DropdownMenu(expanded = newMenuOpen, onDismissRequest = { newMenuOpen = false }) {
          DropdownMenuItem(text = { Text("PowerShell 7 (pwsh)") }, onClick = {
            newMenuOpen = false; onNewSession(GuestShellProfile.POWERSHELL)
          })
          DropdownMenuItem(text = { Text("Bash (Debian)") }, onClick = {
            newMenuOpen = false; onNewSession(GuestShellProfile.BASH)
          })
          DropdownMenuItem(text = { Text("Python 3 REPL") }, onClick = {
            newMenuOpen = false; onNewSession(GuestShellProfile.PYTHON_REPL)
          })
          DropdownMenuItem(text = { Text("Node.js REPL") }, onClick = {
            newMenuOpen = false; onNewSession(GuestShellProfile.NODE_REPL)
          })
        }
      }

      // Theme picker
      Box {
        IconButton(onClick = { themeMenuOpen = true }, modifier = Modifier.testTag("terminal_theme_btn")) {
          Icon(Icons.Filled.Palette, contentDescription = "Terminal theme", tint = tokens.fgMuted, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = themeMenuOpen, onDismissRequest = { themeMenuOpen = false }) {
          TerminalThemeId.entries.forEach { tid ->
            DropdownMenuItem(
              text = { Text(if (tid == settings.terminalThemeId) "✓ ${tid.displayName}" else tid.displayName) },
              onClick = { themeMenuOpen = false; onChangeTerminalTheme(tid) },
            )
          }
        }
      }

      IconButton(onClick = { searchOpen = !searchOpen }, modifier = Modifier.testTag("terminal_search_btn")) {
        Icon(Icons.Filled.Search, contentDescription = "Search scrollback", tint = if (searchOpen) tokens.accent else tokens.fgMuted, modifier = Modifier.size(18.dp))
      }
      IconButton(onClick = {
        val clip = clipboard.getText()?.text ?: return@IconButton
        if (clip.contains('\n')) pendingMultilinePaste = clip
        else activeSession?.writeText(titanInput.formatPaste(clip, bracketedPaste = true))
      }, modifier = Modifier.testTag("terminal_paste")) {
        Icon(Icons.Filled.ContentPaste, contentDescription = "Paste", tint = tokens.fgMuted, modifier = Modifier.size(17.dp))
      }
      IconButton(onClick = {
        activeBuffer?.toPlainText()?.let { clipboard.setText(AnnotatedString(it)) }
      }, modifier = Modifier.testTag("terminal_copy")) {
        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy output", tint = tokens.fgMuted, modifier = Modifier.size(17.dp))
      }
      IconButton(onClick = {
        activeSession?.ringBuffer?.clear()
        activeBuffer?.clear()
        renderTick++
      }, modifier = Modifier.testTag("terminal_clear")) {
        Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear screen", tint = tokens.fgMuted, modifier = Modifier.size(17.dp))
      }
      IconButton(onClick = onToggleComposeBar, modifier = Modifier.testTag("terminal_toggle_compose")) {
        Icon(
          Icons.Filled.Keyboard,
          contentDescription = "Toggle optional compose bar",
          tint = if (settings.showComposeBar) tokens.accent else tokens.fgMuted,
          modifier = Modifier.size(17.dp),
        )
      }
    }

    // 2. Honest Failsafe Banner (ONLY shown if Linux runtime / proot unavailable, Section 4.6)
    if (activeStatus == SessionStatus.FAILSAFE || activeStatus == SessionStatus.KILLED) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(if (activeStatus == SessionStatus.KILLED) Color(0xFF4A1619) else Color(0xFF3E1818))
          .padding(horizontal = 12.dp, vertical = 8.dp)
          .testTag("terminal_failsafe_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = Color(0xFFE74856), modifier = Modifier.size(18.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = if (activeStatus == SessionStatus.KILLED) {
              "Session ended (killed by Android)"
            } else {
              "Limited mode — Linux runtime unavailable"
            },
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = failsafeReason ?: "Tap Doctor to see why and how to fix it.",
            color = Color(0xFFFFD6D6),
            fontSize = 11.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
        TextButton(onClick = onOpenDoctor, modifier = Modifier.testTag("terminal_banner_doctor_btn")) {
          Icon(Icons.Filled.HealthAndSafety, contentDescription = null, tint = Color(0xFFF9F1A5), modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Doctor", color = Color(0xFFF9F1A5), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
      }
    }

    if (!pwshNotice.isNullOrBlank()) {
      Text(
        text = pwshNotice!!,
        color = Color(0xFFF9F1A5),
        fontSize = 11.sp,
        modifier = Modifier.fillMaxWidth().background(Color(0xFF2B2A14)).padding(horizontal = 12.dp, vertical = 4.dp),
      )
    }

    // Optional Search Bar in scrollback
    if (searchOpen) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(tokens.bgSidebar)
          .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        BasicTextField(
          value = searchQuery,
          onValueChange = { searchQuery = it },
          singleLine = true,
          cursorBrush = SolidColor(tokens.accent),
          textStyle = TextStyle(color = tokens.fgActive, fontSize = 13.sp),
          modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(6.dp))
            .background(tokens.bgInput)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("terminal_search_input"),
        )
        Text(
          text = "${activeBuffer?.searchLines(searchQuery)?.size ?: 0} hits",
          color = tokens.fgMuted,
          fontSize = 11.sp,
        )
        IconButton(onClick = { searchOpen = false; searchQuery = "" }) {
          Icon(Icons.Filled.Close, contentDescription = "Close search", tint = tokens.fgMuted, modifier = Modifier.size(16.dp))
        }
      }
    }

    HorizontalDivider(color = tokens.border, thickness = 1.dp)

    // 3. Inline Terminal Viewport — tap anywhere focuses hidden IME-hardened input at the prompt (R6)
    Box(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .background(scheme.background)
        .onSizeChanged { size ->
          val charW = with(density) { (fontSizeSp * 0.6f).sp.toPx() }.coerceAtLeast(1f)
          val lineH = with(density) { (fontSizeSp * 1.38f).sp.toPx() }.coerceAtLeast(1f)
          val cols = (size.width / charW).toInt().coerceIn(20, 300)
          val rows = (size.height / lineH).toInt().coerceIn(5, 160)
          onResize(cols, rows)
        }
        .pointerInput(Unit) {
          detectTransformGestures { _, _, zoom, _ ->
            if (zoom != 1f) {
              val next = (fontSizeSp * zoom).coerceIn(8f, 32f)
              fontSizeSp = next
              onFontSizeChanged(next.toInt())
            }
          }
        }
        .clickable {
          runCatching {
            titanInput.focus()
            focusRequester.requestFocus()
            keyboardController?.show()
          }
        }
        .semantics {
          contentDescription = "Terminal output for ${activeSession?.title ?: "shell"}. Tap to type inline."
          liveRegion = LiveRegionMode.Polite
        },
    ) {
      if (activeSession == null) {
        Column(
          modifier = Modifier.fillMaxSize(),
          verticalArrangement = Arrangement.Center,
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text("No terminal session open", color = scheme.foreground.copy(alpha = 0.7f), fontSize = 14.sp)
          Spacer(Modifier.height(8.dp))
          TextButton(onClick = { onNewSession(settings.defaultShellProfile) }) {
            Text("Start ${settings.defaultShellProfile.label}", color = tokens.accent)
          }
        }
      } else {
        val scroll = activeScroll ?: rememberScrollState()
        val rendered = remember(renderTick, activeSession.id, scheme, searchQuery) {
          activeBuffer?.toAnnotatedString(scheme, showCursor = true, searchHighlight = searchQuery)
            ?: AnnotatedString("")
        }
        SelectionContainer {
          Box(
            modifier = Modifier
              .fillMaxSize()
              .verticalScroll(scroll)
              .padding(horizontal = 10.dp, vertical = 8.dp),
          ) {
            Text(
              text = rendered,
              fontFamily = settings.fontFamily.toFontFamily(),
              fontSize = fontSizeSp.sp,
              lineHeight = (fontSizeSp * 1.38f).sp,
              color = scheme.foreground,
            )
          }
        }

        // Jump to bottom chip when scrolled up
        if (scroll.maxValue - scroll.value > 120) {
          Box(
            modifier = Modifier
              .align(Alignment.BottomEnd)
              .padding(10.dp)
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(16.dp))
              .background(tokens.accent)
              .clickable { coroutineScope.launch { scroll.animateScrollTo(scroll.maxValue) } }
              .padding(horizontal = 10.dp, vertical = 6.dp)
              .testTag("terminal_jump_bottom"),
          ) {
            Icon(Icons.Filled.VerticalAlignBottom, contentDescription = "Jump to bottom", tint = Color.White, modifier = Modifier.size(16.dp))
          }
        }
      }

      // Hidden IME-hardened inline input field (NO visible bottom box by default! R6 / T12)
      if (!settings.showComposeBar && activeSession != null) {
        BasicTextField(
          value = hiddenFieldValue,
          onValueChange = { next ->
            titanInput.handleTextBufferChange(next)
            hiddenFieldValue = TitanInput.PHANTOM_CHAR
          },
          keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = if (settings.keyboardCompatMode) KeyboardType.Password else KeyboardType.Ascii,
            imeAction = ImeAction.Send,
          ),
          keyboardActions = KeyboardActions(
            onSend = {
              titanInput.dispatchInputEvent(TitanInputType.INSERT_LINE_BREAK)
              hiddenFieldValue = TitanInput.PHANTOM_CHAR
            }
          ),
          modifier = Modifier
            .size(1.dp)
            .alpha(0f)
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { ev ->
              if (ev.type == KeyEventType.KeyDown) {
                val handled = titanInput.dispatchKeyDown(ev.nativeKeyEvent.displayLabel.toString(), ev.nativeKeyEvent.keyCode)
                handled != null
              } else false
            }
            .testTag("terminal_inline_input"),
        )
      }
    }

    // Detected clickable URLs / localhost preview / file:line:col chips (Section 6.2 & 6.5, T18)
    if (detectedLinks.isNotEmpty()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(tokens.bgSidebar)
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        detectedLinks.forEach { link ->
          Row(
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(6.dp))
              .background(if (link.isLocalhostServer) tokens.accent.copy(alpha = 0.2f) else tokens.bgInput)
              .border(1.dp, if (link.isLocalhostServer) tokens.accent else tokens.border, RoundedCornerShape(6.dp))
              .clickable {
                if (link.isUrl) onOpenUrl(link.text)
                else if (link.filePath != null) onOpenFileLine(link.filePath, link.line ?: 1)
              }
              .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            if (link.isLocalhostServer) {
              Icon(Icons.Filled.OpenInBrowser, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(13.dp))
            }
            Text(
              text = if (link.isLocalhostServer) "Open preview ${link.text.substringAfter("://")}" else link.text.take(40),
              color = if (link.isLocalhostServer) tokens.accent else tokens.fg,
              fontSize = 11.sp,
              maxLines = 1,
            )
          }
        }
        IconButton(onClick = { detectedLinks = emptyList() }) {
          Icon(Icons.Filled.Close, contentDescription = "Dismiss links", tint = tokens.fgMuted, modifier = Modifier.size(14.dp))
        }
      }
    }

    // 4. Status line above extra keys: shell, cwd, last exit code (OSC 133)
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .background(Color(0xFF1A1A1B))
        .padding(horizontal = 10.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "${activeSession?.profile?.shortLabel ?: "shell"} · $activeCwd",
        color = tokens.fgMuted,
        fontSize = 10.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (activeExitCode != null) {
          Text(
            text = "exit $activeExitCode",
            color = if (activeExitCode == 0) Color(0xFF16C60C) else Color(0xFFE74856),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
          )
        }
        if (activeStatus == SessionStatus.EXITED || activeStatus == SessionStatus.KILLED) {
          Text(
            text = "Restart",
            color = tokens.accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable {
              activeSession?.let { s ->
                buffers[s.id]?.clear()
                onRestartSession(s.id)
              }
            },
          )
        }
      }
    }

    // 5. Sticky Extra-Keys Row (Section 6.2, T11)
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .background(tokens.bgSidebar)
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 6.dp, vertical = 4.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      ExtraKeyChip("Esc", StickyModifierState.OFF) {
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        titanInput.dispatchKeyDown("Escape")
      }
      ExtraKeyChip("Tab", StickyModifierState.OFF) {
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        titanInput.dispatchKeyDown("Tab")
      }
      ExtraKeyChip("Ctrl", modifiers.ctrl) {
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val now = System.currentTimeMillis()
        val dbl = (now - lastCtrlTapMs) < 350L
        lastCtrlTapMs = now
        titanInput.setModifiers(modifiers.toggleCtrl(doubleTap = dbl))
      }
      ExtraKeyChip("Alt", modifiers.alt) {
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val now = System.currentTimeMillis()
        val dbl = (now - lastAltTapMs) < 350L
        lastAltTapMs = now
        titanInput.setModifiers(modifiers.toggleAlt(doubleTap = dbl))
      }
      ExtraKeyChip("Shift", modifiers.shift) {
        if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val now = System.currentTimeMillis()
        val dbl = (now - lastShiftTapMs) < 350L
        lastShiftTapMs = now
        titanInput.setModifiers(modifiers.toggleShift(doubleTap = dbl))
      }
      listOf(
        "←" to "ArrowLeft",
        "↓" to "ArrowDown",
        "↑" to "ArrowUp",
        "→" to "ArrowRight",
        "Home" to "Home",
        "End" to "End",
        "PgUp" to "PageUp",
        "PgDn" to "PageDown",
      ).forEach { (label, keyName) ->
        ExtraKeyChip(label, StickyModifierState.OFF) {
          if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          titanInput.dispatchKeyDown(keyName)
        }
      }
      listOf("|", "~", "/", "\\", "-", "_", "$", ">", "<", "&", "*", "'", "\"", "{", "}", "[", "]", "(", ")", ":").forEach { sym ->
        ExtraKeyChip(sym, StickyModifierState.OFF) {
          if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          titanInput.dispatchInputEvent(TitanInputType.INSERT_TEXT, sym)
        }
      }
    }

    // 6. OPTIONAL Compose Bar — OFF by default (R6, T12, T13)
    if (settings.showComposeBar && activeSession != null) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(tokens.bgEditor)
          .border(1.dp, tokens.border)
          .padding(horizontal = 8.dp, vertical = 6.dp)
          .testTag("terminal_compose_bar"),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        BasicTextField(
          value = composeText,
          onValueChange = { composeText = it },
          singleLine = false,
          maxLines = 3,
          cursorBrush = SolidColor(tokens.accent),
          textStyle = TextStyle(color = tokens.fgActive, fontFamily = settings.fontFamily.toFontFamily(), fontSize = 13.sp),
          decorationBox = { inner ->
            if (composeText.isEmpty()) Text("Compose bar (for long pastes)…", color = tokens.fgMuted, fontSize = 12.sp)
            inner()
          },
          modifier = Modifier
            .weight(1f)
            .focusRequester(focusRequester)
            .testTag("terminal_compose_input"),
        )
        IconButton(
          onClick = {
            if (composeText.isNotEmpty()) {
              activeSession.writeText(titanInput.formatPaste(composeText, bracketedPaste = true) + "\r")
              composeText = ""
            }
          },
          modifier = Modifier.testTag("terminal_compose_send"),
        ) {
          Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send composed text", tint = tokens.accent, modifier = Modifier.size(18.dp))
        }
      }
    }
  }

  // Multi-line bracketed paste confirmation (T17)
  if (pendingMultilinePaste != null) {
    val pastePayload = pendingMultilinePaste!!
    AlertDialog(
      onDismissRequest = { pendingMultilinePaste = null },
      containerColor = tokens.bgSidebar,
      title = { Text("Paste multi-line text?", color = tokens.fgActive, fontSize = 15.sp) },
      text = {
        Text(
          "This clipboard text contains ${pastePayload.count { it == '\n' } + 1} lines and may execute commands immediately.",
          color = tokens.fg,
          fontSize = 12.sp,
        )
      },
      confirmButton = {
        TextButton(onClick = {
          activeSession?.writeText(titanInput.formatPaste(pastePayload, bracketedPaste = true))
          pendingMultilinePaste = null
        }) { Text("Paste", color = tokens.accent) }
      },
      dismissButton = {
        TextButton(onClick = { pendingMultilinePaste = null }) { Text("Cancel", color = tokens.fgMuted) }
      },
    )
  }

  // Rename session dialog (T15)
  if (renameTarget != null) {
    val target = renameTarget!!
    AlertDialog(
      onDismissRequest = { renameTarget = null },
      containerColor = tokens.bgSidebar,
      title = { Text("Rename session", color = tokens.fgActive, fontSize = 15.sp) },
      text = {
        OutlinedTextField(
          value = renameText,
          onValueChange = { renameText = it },
          singleLine = true,
          label = { Text("Tab name") },
        )
      },
      confirmButton = {
        TextButton(onClick = {
          onRenameSession(target.id, renameText)
          renameTarget = null
        }) { Text("Save", color = tokens.accent) }
      },
      dismissButton = {
        TextButton(onClick = { renameTarget = null }) { Text("Cancel", color = tokens.fgMuted) }
      },
    )
  }
}

@Composable
private fun ExtraKeyChip(label: String, state: StickyModifierState, onClick: () -> Unit) {
  val tokens = TitanTheme.tokens
  val bg = when (state) {
    StickyModifierState.LOCKED -> Color(0xFF16C60C)
    StickyModifierState.LATCHED -> tokens.accent
    StickyModifierState.OFF -> tokens.bgInput
  }
  val fg = if (state == StickyModifierState.OFF) tokens.fg else Color.White
  Box(
    modifier = Modifier
      .minimumInteractiveComponentSize()
      .clip(RoundedCornerShape(6.dp))
      .background(bg)
      .border(1.dp, if (state == StickyModifierState.OFF) tokens.border else bg, RoundedCornerShape(6.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 6.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = if (state == StickyModifierState.LOCKED) "$label•" else label,
      color = fg,
      fontSize = 11.sp,
      fontWeight = FontWeight.Medium,
    )
  }
}
