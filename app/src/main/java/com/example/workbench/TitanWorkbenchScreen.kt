package com.example.workbench

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.editor.CodeEditorPane
import com.example.editor.DiagnosticSeverity
import com.example.editor.EditorTabsAndBreadcrumbs
import com.example.editor.FindReplaceBar
import com.example.editor.SymbolExtractor
import com.example.editor.SyntaxHighlighter
import com.example.editor.offsetToLineCol
import com.example.explorer.ExplorerSidebarView
import com.example.palette.CommandPaletteOverlay
import com.example.palette.GoToLineDialog
import com.example.palette.PaletteCommand
import com.example.run.ExtensionsPlaceholderView
import com.example.run.HtmlPreviewDialog
import com.example.run.RunSidebarView
import com.example.run.SettingsSidebarView
import com.example.scm.ScmSidebarView
import com.example.search.SearchSidebarView
import com.example.terminal.TerminalPanelView
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.TitanTheme
import com.example.ui.theme.TitanThemeId

@Composable
fun TitanWorkbenchScreen(viewModel: WorkbenchViewModel) {
  val state by viewModel.uiState.collectAsState()
  val settings by viewModel.settings.collectAsState()
  val tokens = TitanTheme.tokens
  val haptics = LocalHapticFeedback.current

  val outputListState = rememberLazyListState()
  val problemsListState = rememberLazyListState()

  val importZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) viewModel.importZip(uri)
  }
  val exportZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
    if (uri != null) viewModel.exportZip(uri)
  }
  val openFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
    if (uri != null) viewModel.importDeviceFolder(uri)
  }

  BackHandler(enabled = state.htmlPreviewVisible || state.commandPaletteOpen || state.findVisible || state.drawerOpen || state.bottomPanelOpen) {
    when {
      state.htmlPreviewVisible -> viewModel.closeHtmlPreview()
      state.commandPaletteOpen -> viewModel.closeCommandPalette()
      state.findVisible -> viewModel.toggleFindBar()
      state.drawerOpen -> viewModel.setDrawerOpen(false)
      state.bottomPanelOpen -> viewModel.toggleBottomPanel()
    }
  }

  BoxWithConstraints(
    modifier = Modifier
      .fillMaxSize()
      .background(tokens.bgEditor)
      .statusBarsPadding()
      .imePadding(),
  ) {
    val isWideLayout = maxWidth >= 720.dp
    val totalHeightDp = maxHeight
    val drawerState = rememberDrawerState(if (state.drawerOpen) DrawerValue.Open else DrawerValue.Closed)

    LaunchedEffect(state.drawerOpen, isWideLayout) {
      if (!isWideLayout) {
        if (state.drawerOpen && !drawerState.isOpen) drawerState.open()
        else if (!state.drawerOpen && drawerState.isOpen) drawerState.close()
      }
    }
    LaunchedEffect(drawerState.isOpen) {
      if (!isWideLayout && drawerState.isOpen != state.drawerOpen) {
        viewModel.setDrawerOpen(drawerState.isOpen)
      }
    }

    val sidebarContent: @Composable () -> Unit = {
      when (state.activeSidebarTab) {
        ActivityTab.EXPLORER -> ExplorerSidebarView(
          nodes = state.nodes,
          activeFilePath = state.activeTabPath,
          onOpenFile = { path -> viewModel.openFile(path) },
          onCreateFile = { parent, name -> viewModel.createFile(parent, name) },
          onCreateFolder = { parent, name -> viewModel.createFolder(parent, name) },
          onRename = { path, newName -> viewModel.renameNode(path, newName) },
          onDuplicate = { path -> viewModel.duplicateNode(path) },
          onDelete = { path -> viewModel.deleteNode(path) },
          onMove = { src, dst -> viewModel.moveNode(src, dst) },
          onImportZip = { importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed")) },
          onExportZip = { exportZipLauncher.launch("titancode-workspace.zip") },
          onOpenDeviceFolder = { openFolderLauncher.launch(null) },
          onRefresh = { viewModel.refreshWorkspaceTree() },
        )
        ActivityTab.SEARCH -> SearchSidebarView(
          results = state.searchResults,
          onRunSearch = { q, r, c, w, inc, exc -> viewModel.runWorkspaceSearch(q, r, c, w, inc, exc) },
          onOpenMatch = { path, line -> viewModel.openFile(path, targetLine = line) },
        )
        ActivityTab.SCM -> ScmSidebarView(
          branch = state.gitBranch,
          changes = state.scmChanges,
          stagedPaths = state.stagedPaths,
          commits = state.commitHistory,
          onToggleStage = { viewModel.toggleStagePath(it) },
          onStageAll = { viewModel.stageAll() },
          onCommit = { viewModel.commitStaged(it) },
          onOpenFile = { viewModel.openFile(it) },
        )
        ActivityTab.RUN -> RunSidebarView(
          activeTab = state.activeTab,
          nodes = state.nodes,
          onRunHtml = { viewModel.runHtmlPreview(it) },
          onRunJs = { path, code -> viewModel.runJsSandbox(path, code) },
          onOpenTerminal = { viewModel.openBottomPanel(BottomPanelTab.TERMINAL) },
        )
        ActivityTab.EXTENSIONS -> ExtensionsPlaceholderView()
        ActivityTab.SETTINGS -> SettingsSidebarView(
          settings = settings,
          onUpdateSettings = { viewModel.updateSettings(it) },
          onReconnectTerminals = {
            state.activeTerminalId?.let { viewModel.reconnectTerminalSession(it) }
            viewModel.openBottomPanel(BottomPanelTab.TERMINAL)
          },
        )
      }
    }

    val workbenchCore: @Composable () -> Unit = {
      var tabletSidebarWidthDp by remember { mutableFloatStateOf(270f) }

      Column(modifier = Modifier.fillMaxSize()) {
        TopWorkbenchBar(
          activeFileName = state.activeTab?.name ?: "TitanCode",
          isDirty = state.activeTab?.isDirty == true,
          isRunning = state.isRunningScript,
          onMenuClick = {
            if (isWideLayout) {
              viewModel.selectActivityTab(state.activeSidebarTab, isWideLayout = true)
            } else {
              viewModel.setDrawerOpen(!state.drawerOpen)
            }
          },
          onRunClick = { viewModel.runActiveOrProject() },
          onStopClick = { viewModel.stopRunningScript() },
          onTerminalToggle = { viewModel.toggleBottomPanel() },
          onCommandPalette = { viewModel.openCommandPalette("") },
        )

        HorizontalDivider(color = tokens.border, thickness = 1.dp)

        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
          if (isWideLayout) {
            LeftActivityRail(
              activeTab = state.activeSidebarTab,
              sidebarVisible = state.desktopSidebarVisible,
              onSelectTab = { tab ->
                if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                viewModel.selectActivityTab(tab, isWideLayout = true)
              },
            )
            if (state.desktopSidebarVisible) {
              Box(modifier = Modifier.width(tabletSidebarWidthDp.dp).fillMaxHeight()) {
                sidebarContent()
              }
              val density = LocalDensity.current
              Box(
                modifier = Modifier
                  .width(6.dp)
                  .fillMaxHeight()
                  .background(tokens.border)
                  .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                      change.consume()
                      val deltaDp = with(density) { dragAmount.x.toDp().value }
                      tabletSidebarWidthDp = (tabletSidebarWidthDp + deltaDp).coerceIn(200f, 440f)
                    }
                  },
              )
            }
          }

          Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            val panelFraction = if (state.bottomPanelOpen) state.bottomPanelFraction.coerceIn(0.28f, 1.0f) else 0f
            val editorWeight = (1f - panelFraction).coerceAtLeast(0.001f)

            if (panelFraction < 0.98f) {
              Column(modifier = Modifier.weight(editorWeight).fillMaxWidth()) {
                EditorTabsAndBreadcrumbs(
                  tabs = state.tabs,
                  activePath = state.activeTabPath,
                  onSelectTab = { path ->
                    if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    viewModel.selectTab(path)
                  },
                  onCloseTab = { viewModel.closeTab(it) },
                  onCloseOthers = { viewModel.closeOtherTabs(it) },
                  onCloseSaved = { viewModel.closeSavedTabs() },
                  onBreadcrumbClick = { viewModel.openCommandPalette("@") },
                )

                AnimatedVisibility(visible = state.findVisible) {
                  val activeTab = state.activeTab
                  val matchCount = if (activeTab != null) {
                    SyntaxHighlighter.findMatchRanges(
                      activeTab.content,
                      state.findQuery,
                      state.findRegex,
                      state.findCaseSensitive,
                    ).size
                  } else 0
                  FindReplaceBar(
                    query = state.findQuery,
                    replacement = state.replaceText,
                    isRegex = state.findRegex,
                    caseSensitive = state.findCaseSensitive,
                    matchCount = matchCount,
                    activeMatchIndex = state.activeMatchIndex.coerceIn(0, (matchCount - 1).coerceAtLeast(0)),
                    showReplace = state.findShowReplace,
                    onQueryChange = { viewModel.setFindQuery(it) },
                    onReplacementChange = { viewModel.setReplaceText(it) },
                    onToggleRegex = { viewModel.toggleFindRegex() },
                    onToggleCase = { viewModel.toggleFindCase() },
                    onPrevMatch = { viewModel.navigateFindMatch(-1) },
                    onNextMatch = { viewModel.navigateFindMatch(1) },
                    onReplaceOne = { viewModel.replaceCurrentMatch() },
                    onReplaceAll = { viewModel.replaceAllMatches() },
                    onToggleShowReplace = { viewModel.toggleFindShowReplace() },
                    onClose = { viewModel.toggleFindBar() },
                  )
                }

                CodeEditorPane(
                  tab = state.activeTab,
                  settings = settings,
                  findQuery = if (state.findVisible) state.findQuery else "",
                  findRegex = state.findRegex,
                  findCaseSensitive = state.findCaseSensitive,
                  activeMatchIndex = state.activeMatchIndex,
                  scrollToLineRequest = state.scrollToLineRequest,
                  onContentChange = { text, c, selEnd -> viewModel.onEditorContentChange(text, c, selEnd) },
                  onCursorChange = { c, selEnd -> viewModel.onEditorCursorChange(c, selEnd) },
                  onUndo = { viewModel.undoActiveTab() },
                  onRedo = { viewModel.redoActiveTab() },
                  onToggleFind = { viewModel.toggleFindBar() },
                  onToggleWordWrap = { viewModel.updateSettings { it.copy(wordWrap = !it.wordWrap) } },
                  onToggleMinimap = { viewModel.updateSettings { it.copy(minimapEnabled = !it.minimapEnabled) } },
                  onToggleFoldLine = { viewModel.toggleFoldLine(it) },
                  onOpenCommandPalette = { viewModel.openCommandPalette("") },
                  modifier = Modifier.weight(1f),
                )
              }
            }

            if (state.bottomPanelOpen) {
              BottomWorkbenchPanel(
                state = state,
                outputListState = outputListState,
                problemsListState = problemsListState,
                totalHeightPx = with(LocalDensity.current) { totalHeightDp.toPx() }.coerceAtLeast(300f),
                onDragFraction = { viewModel.setBottomPanelFraction(it) },
                onSnapFraction = { viewModel.setBottomPanelFraction(it) },
                onSelectPanelTab = { viewModel.openBottomPanel(it) },
                onClosePanel = { viewModel.toggleBottomPanel() },
                onSelectTerminal = { viewModel.selectTerminalSession(it) },
                onNewTerminal = { viewModel.createTerminalSession() },
                onCloseTerminal = { viewModel.closeTerminalSession(it) },
                onToggleSplit = { viewModel.toggleTerminalSplit() },
                onReconnectTerminal = { viewModel.reconnectTerminalSession(it) },
                onDismissMissingHint = { viewModel.dismissMissingCommandHint() },
                onRunInAppFromHint = {
                  viewModel.dismissMissingCommandHint()
                  viewModel.runActiveOrProject()
                },
                onOpenTerminalSettings = {
                  viewModel.dismissMissingCommandHint()
                  viewModel.selectActivityTab(ActivityTab.SETTINGS, isWideLayout = isWideLayout)
                },
                onOpenProblem = { path, line -> viewModel.openFile(path, targetLine = line) },
                onClearOutput = { viewModel.clearOutput() },
                onToggleOutputAutoScroll = { viewModel.toggleOutputAutoScroll() },
                onSubmitRunnerStdin = { viewModel.submitRunnerStdin(it) },
                onStopRunner = { viewModel.stopRunningScript() },
                settings = settings,
                modifier = Modifier.weight(panelFraction.coerceAtLeast(0.28f)).fillMaxWidth(),
              )
            }
          }
        }

        if (!isWideLayout) {
          HorizontalDivider(color = tokens.border, thickness = 1.dp)
          PhoneBottomActivityBar(
            activeTab = state.activeSidebarTab,
            drawerOpen = state.drawerOpen,
            onSelectTab = { tab ->
              if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              viewModel.selectActivityTab(tab, isWideLayout = false)
            },
          )
        }

        WorkbenchStatusBar(
          branch = state.gitBranch,
          errorCount = state.errorCount,
          warningCount = state.warningCount,
          activeTab = state.activeTab,
          tabSize = settings.tabSize,
          lastExitCode = state.lastExitCode,
          toastMessage = state.statusToast,
          onErrorsClick = { viewModel.openBottomPanel(BottomPanelTab.PROBLEMS) },
          onLineColClick = { if (state.activeTab != null) viewModel.setGoToLineOpen(true) },
          onExitCodeClick = { viewModel.openBottomPanel(BottomPanelTab.OUTPUT) },
          onTerminalClick = { viewModel.openBottomPanel(BottomPanelTab.TERMINAL) },
          modifier = if (isWideLayout) Modifier.navigationBarsPadding() else Modifier,
        )
      }
    }

    if (isWideLayout) {
      workbenchCore()
    } else {
      ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = true,
        drawerContent = {
          ModalDrawerSheet(
            modifier = Modifier.fillMaxWidth(0.82f),
            drawerContainerColor = tokens.bgSidebar,
            windowInsets = WindowInsets(0, 0, 0, 0),
          ) {
            sidebarContent()
          }
        },
        content = workbenchCore,
      )
    }

    if (state.commandPaletteOpen) {
      val activeTab = state.activeTab
      val symbols = remember(activeTab?.content, activeTab?.language) {
        if (activeTab != null) SymbolExtractor.extract(activeTab.content, activeTab.language) else emptyList()
      }
      val commands = remember(state.activeTabPath, settings.themeId, state.bottomPanelOpen) {
        listOf(
          PaletteCommand("save", "File: Save", "Write active file to workspace", "Ctrl+S") { viewModel.saveActiveFile() },
          PaletteCommand("find", "Edit: Find & Replace", "Toggle find/replace bar", "Ctrl+F") { viewModel.toggleFindBar() },
          PaletteCommand("goto", "Go: Go to Line...", "Jump to line number", "Ctrl+G") { viewModel.setGoToLineOpen(true) },
          PaletteCommand("term", "View: Toggle Terminal", "Open or close integrated terminal", "Ctrl+`") { viewModel.openBottomPanel(BottomPanelTab.TERMINAL) },
          PaletteCommand("probs", "View: Toggle Problems", "Inspect workspace diagnostics") { viewModel.openBottomPanel(BottomPanelTab.PROBLEMS) },
          PaletteCommand("out", "View: Toggle Output", "Inspect Run & Debug output") { viewModel.openBottomPanel(BottomPanelTab.OUTPUT) },
          PaletteCommand("run", "Run: Execute Active File / Preview", "Preview HTML or run JS/MJS") { viewModel.runActiveOrProject() },
          PaletteCommand("stop", "Run: Stop Running Process", "Terminate active Node runner") { viewModel.stopRunningScript() },
          PaletteCommand("wrap", "View: Toggle Word Wrap", "Wrap long lines in editor") {
            viewModel.updateSettings { it.copy(wordWrap = !it.wordWrap) }
          },
          PaletteCommand("minimap", "View: Toggle Minimap", "Show/hide code minimap") {
            viewModel.updateSettings { it.copy(minimapEnabled = !it.minimapEnabled) }
          },
          PaletteCommand("theme_dark", "Preferences: Color Theme -> Dark+", "Switch to VS Code Dark+") {
            viewModel.updateSettings { it.copy(themeId = TitanThemeId.DARK_PLUS) }
          },
          PaletteCommand("theme_light", "Preferences: Color Theme -> Light+", "Switch to VS Code Light+") {
            viewModel.updateSettings { it.copy(themeId = TitanThemeId.LIGHT_PLUS) }
          },
          PaletteCommand("theme_hc", "Preferences: Color Theme -> High Contrast", "Switch to High Contrast") {
            viewModel.updateSettings { it.copy(themeId = TitanThemeId.HIGH_CONTRAST) }
          },
        )
      }
      CommandPaletteOverlay(
        initialQuery = state.commandPaletteInitialQuery,
        files = state.nodes,
        symbols = symbols,
        commands = commands,
        onOpenFile = { viewModel.openFile(it) },
        onJumpToLine = { viewModel.jumpToLine(it) },
        onDismiss = { viewModel.closeCommandPalette() },
      )
    }

    if (state.goToLineOpen && state.activeTab != null) {
      val lineCount = state.activeTab?.content?.count { it == '\n' }?.plus(1) ?: 1
      GoToLineDialog(
        maxLine = lineCount,
        onDismiss = { viewModel.setGoToLineOpen(false) },
        onGoToLine = { viewModel.jumpToLine(it) },
      )
    }

    if (state.htmlPreviewVisible) {
      HtmlPreviewDialog(
        title = state.htmlPreviewTitle,
        htmlContent = state.htmlPreviewContent,
        workspaceRoot = viewModel.workspaceRepo.workspaceRoot,
        onConsoleLog = { lvl, msg -> viewModel.appendOutput(lvl, msg) },
        onDismiss = { viewModel.closeHtmlPreview() },
      )
    }
  }
}

@Composable
private fun TopWorkbenchBar(
  activeFileName: String,
  isDirty: Boolean,
  isRunning: Boolean,
  onMenuClick: () -> Unit,
  onRunClick: () -> Unit,
  onStopClick: () -> Unit,
  onTerminalToggle: () -> Unit,
  onCommandPalette: () -> Unit,
) {
  val tokens = TitanTheme.tokens
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .height(48.dp)
      .background(tokens.bgTitleBar)
      .padding(horizontal = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    IconButton(onClick = onMenuClick, modifier = Modifier.testTag("topbar_menu")) {
      Icon(Icons.Filled.Menu, contentDescription = "Toggle Sidebar", tint = tokens.fgActive, modifier = Modifier.size(20.dp))
    }
    Text(
      text = if (isDirty) "$activeFileName ●" else activeFileName,
      color = tokens.fgActive,
      fontSize = 14.sp,
      fontWeight = FontWeight.Medium,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
    )
    if (isRunning) {
      Row(
        modifier = Modifier
          .minimumInteractiveComponentSize()
          .clip(RoundedCornerShape(4.dp))
          .background(tokens.error.copy(alpha = 0.22f))
          .border(1.dp, tokens.error, RoundedCornerShape(4.dp))
          .clickable(onClick = onStopClick)
          .padding(horizontal = 8.dp, vertical = 4.dp)
          .testTag("topbar_stop_chip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Icon(Icons.Filled.Stop, contentDescription = "Stop running process", tint = tokens.error, modifier = Modifier.size(14.dp))
        Text("RUNNING… (Stop)", color = tokens.error, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
      }
      Spacer(modifier = Modifier.width(4.dp))
    } else {
      IconButton(onClick = onRunClick, modifier = Modifier.testTag("topbar_run")) {
        Icon(Icons.Filled.PlayArrow, contentDescription = "Run active file", tint = tokens.ansiBrightGreen, modifier = Modifier.size(22.dp))
      }
    }
    IconButton(onClick = onTerminalToggle, modifier = Modifier.testTag("topbar_terminal")) {
      Icon(Icons.Filled.Terminal, contentDescription = "Toggle bottom panel", tint = tokens.fg, modifier = Modifier.size(19.dp))
    }
    Box(
      modifier = Modifier
        .minimumInteractiveComponentSize()
        .clip(RoundedCornerShape(4.dp))
        .background(tokens.bgInput)
        .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
        .clickable(onClick = onCommandPalette)
        .padding(horizontal = 10.dp, vertical = 6.dp)
        .testTag("topbar_palette"),
      contentAlignment = Alignment.Center,
    ) {
      Text("⌘P", color = tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
  }
}

@Composable
private fun PhoneBottomActivityBar(
  activeTab: ActivityTab,
  drawerOpen: Boolean,
  onSelectTab: (ActivityTab) -> Unit,
) {
  val tokens = TitanTheme.tokens
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .background(tokens.bgActivityBar)
      .navigationBarsPadding()
      .height(52.dp),
    horizontalArrangement = Arrangement.SpaceEvenly,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    ActivityTab.entries.forEach { tab ->
      val selected = drawerOpen && activeTab == tab
      val icon = activityTabIcon(tab)
      val enabled = tab != ActivityTab.EXTENSIONS
      IconButton(
        onClick = { onSelectTab(tab) },
        modifier = Modifier.testTag("activity_${tab.name}"),
      ) {
        Icon(
          imageVector = icon,
          contentDescription = if (enabled) tab.label else "${tab.label} (coming soon)",
          tint = when {
            selected -> tokens.fgActive
            !enabled -> tokens.fgMuted.copy(alpha = 0.5f)
            else -> tokens.fgMuted
          },
          modifier = Modifier.size(22.dp),
        )
      }
    }
  }
}

@Composable
private fun LeftActivityRail(
  activeTab: ActivityTab,
  sidebarVisible: Boolean,
  onSelectTab: (ActivityTab) -> Unit,
) {
  val tokens = TitanTheme.tokens
  Column(
    modifier = Modifier
      .width(52.dp)
      .fillMaxHeight()
      .background(tokens.bgActivityBar)
      .padding(vertical = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    ActivityTab.entries.forEach { tab ->
      val selected = sidebarVisible && activeTab == tab
      val enabled = tab != ActivityTab.EXTENSIONS
      Row(verticalAlignment = Alignment.CenterVertically) {
        if (selected) {
          Box(modifier = Modifier.width(2.dp).height(28.dp).background(tokens.accent))
        } else {
          Spacer(modifier = Modifier.width(2.dp))
        }
        IconButton(
          onClick = { onSelectTab(tab) },
          modifier = Modifier.testTag("rail_${tab.name}"),
        ) {
          Icon(
            imageVector = activityTabIcon(tab),
            contentDescription = tab.label,
            tint = when {
              selected -> tokens.fgActive
              !enabled -> tokens.fgMuted.copy(alpha = 0.5f)
              else -> tokens.fgMuted
            },
            modifier = Modifier.size(22.dp),
          )
        }
      }
    }
  }
}

private fun activityTabIcon(tab: ActivityTab): ImageVector = when (tab) {
  ActivityTab.EXPLORER -> Icons.Filled.FolderCopy
  ActivityTab.SEARCH -> Icons.Filled.Search
  ActivityTab.SCM -> Icons.Filled.AccountTree
  ActivityTab.RUN -> Icons.Filled.BugReport
  ActivityTab.EXTENSIONS -> Icons.Filled.Extension
  ActivityTab.SETTINGS -> Icons.Filled.Settings
}

@Composable
private fun BottomWorkbenchPanel(
  state: WorkbenchUiState,
  outputListState: LazyListState,
  problemsListState: LazyListState,
  totalHeightPx: Float,
  onDragFraction: (Float) -> Unit,
  onSnapFraction: (Float) -> Unit,
  onSelectPanelTab: (BottomPanelTab) -> Unit,
  onClosePanel: () -> Unit,
  onSelectTerminal: (String) -> Unit,
  onNewTerminal: () -> Unit,
  onCloseTerminal: (String) -> Unit,
  onToggleSplit: () -> Unit,
  onReconnectTerminal: (String) -> Unit,
  onDismissMissingHint: () -> Unit,
  onRunInAppFromHint: () -> Unit,
  onOpenTerminalSettings: () -> Unit,
  onOpenProblem: (String, Int) -> Unit,
  onClearOutput: () -> Unit,
  onToggleOutputAutoScroll: () -> Unit,
  onSubmitRunnerStdin: (String) -> Unit,
  onStopRunner: () -> Unit,
  settings: com.example.settings.TitanSettings,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  val clipboard = LocalClipboardManager.current

  Column(modifier = modifier.background(tokens.bgPanel)) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(14.dp)
        .background(tokens.bgSidebar)
        .pointerInput(totalHeightPx) {
          detectDragGestures(
            onDragEnd = {
              val snapped = when {
                state.bottomPanelFraction < 0.45f -> 0.30f
                state.bottomPanelFraction < 0.80f -> 0.60f
                else -> 1.0f
              }
              onSnapFraction(snapped)
            },
          ) { change, dragAmount ->
            change.consume()
            val deltaFrac = -dragAmount.y / totalHeightPx
            onDragFraction(state.bottomPanelFraction + deltaFrac)
          }
        },
      contentAlignment = Alignment.Center,
    ) {
      Box(
        modifier = Modifier
          .width(36.dp)
          .height(3.dp)
          .clip(RoundedCornerShape(2.dp))
          .background(tokens.fgMuted.copy(alpha = 0.7f)),
      )
    }

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .background(tokens.bgSidebar)
        .padding(horizontal = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BottomPanelTab.entries.forEach { tab ->
          val active = state.bottomPanelTab == tab
          val label = when (tab) {
            BottomPanelTab.PROBLEMS -> "${tab.label} (${state.diagnostics.size})"
            else -> tab.label
          }
          Column(
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .clickable { onSelectPanelTab(tab) }
              .padding(horizontal = 4.dp, vertical = 8.dp)
              .testTag("panel_tab_${tab.name}"),
          ) {
            Text(
              text = label,
              color = if (active) tokens.fgActive else tokens.fgMuted,
              fontSize = 11.sp,
              fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            )
            if (active) {
              Spacer(modifier = Modifier.height(2.dp))
              Box(modifier = Modifier.width(38.dp).height(2.dp).background(tokens.accent))
            }
          }
        }
      }
      IconButton(onClick = { onSnapFraction(if (state.bottomPanelFraction > 0.8f) 0.6f else 1.0f) }) {
        Icon(
          imageVector = if (state.bottomPanelFraction > 0.8f) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
          contentDescription = "Resize panel",
          tint = tokens.fgMuted,
          modifier = Modifier.size(18.dp),
        )
      }
      IconButton(onClick = onClosePanel, modifier = Modifier.testTag("panel_close")) {
        Icon(Icons.Filled.Close, contentDescription = "Close panel", tint = tokens.fgMuted, modifier = Modifier.size(18.dp))
      }
    }

    HorizontalDivider(color = tokens.border, thickness = 1.dp)

    when (state.bottomPanelTab) {
      BottomPanelTab.TERMINAL -> TerminalPanelView(
        sessions = state.terminalSessions,
        activeSessionId = state.activeTerminalId,
        splitEnabled = state.terminalSplit,
        settings = settings,
        missingCommandHint = state.missingCommandHint,
        onDismissMissingHint = onDismissMissingHint,
        onRunInAppFromHint = onRunInAppFromHint,
        onOpenTerminalSettings = onOpenTerminalSettings,
        onSelectSession = onSelectTerminal,
        onNewSession = onNewTerminal,
        onCloseSession = onCloseTerminal,
        onToggleSplit = onToggleSplit,
        onReconnect = onReconnectTerminal,
        modifier = Modifier.weight(1f),
      )
      BottomPanelTab.PROBLEMS -> {
        if (state.diagnostics.isEmpty()) {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No problems detected in workspace.", color = tokens.fgMuted, fontSize = 13.sp)
          }
        } else {
          LazyColumn(state = problemsListState, modifier = Modifier.fillMaxSize()) {
            items(state.diagnostics) { diag ->
              val icon = when (diag.severity) {
                DiagnosticSeverity.ERROR -> Icons.Filled.ErrorOutline
                DiagnosticSeverity.WARNING -> Icons.Filled.WarningAmber
                DiagnosticSeverity.INFO -> Icons.Filled.Info
              }
              val tint = when (diag.severity) {
                DiagnosticSeverity.ERROR -> tokens.error
                DiagnosticSeverity.WARNING -> tokens.warning
                DiagnosticSeverity.INFO -> tokens.info
              }
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable { onOpenProblem(diag.filePath, diag.line) }
                  .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(icon, contentDescription = diag.severity.name, tint = tint, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(diag.message, color = tokens.fg, fontSize = 12.sp)
                  Text("${diag.filePath} [${diag.line}, ${diag.column}]", color = tokens.fgMuted, fontSize = 11.sp)
                }
              }
            }
          }
        }
      }
      BottomPanelTab.OUTPUT -> {
        LaunchedEffect(state.outputLogs.size, state.outputAutoScroll) {
          if (state.outputAutoScroll && state.outputLogs.isNotEmpty()) {
            outputListState.scrollToItem(state.outputLogs.lastIndex)
          }
        }

        Column(modifier = Modifier.fillMaxSize()) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .background(tokens.bgSidebar)
              .padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            if (state.isRunningScript) {
              IconButton(onClick = onStopRunner, modifier = Modifier.testTag("output_stop_btn")) {
                Icon(Icons.Filled.Stop, contentDescription = "Stop script", tint = tokens.error, modifier = Modifier.size(18.dp))
              }
            }
            IconButton(onClick = onToggleOutputAutoScroll, modifier = Modifier.testTag("output_autoscroll_btn")) {
              Icon(
                Icons.Filled.VerticalAlignBottom,
                contentDescription = "Toggle auto-scroll",
                tint = if (state.outputAutoScroll) tokens.accent else tokens.fgMuted,
                modifier = Modifier.size(17.dp),
              )
            }
            IconButton(
              onClick = {
                val allText = state.outputLogs.joinToString("\n") { entry ->
                  val base = "[${entry.timestamp}] [${entry.level}] ${entry.message}"
                  if (entry.stack.isNullOrBlank()) base else "$base\n${entry.stack}"
                }
                clipboard.setText(AnnotatedString(allText))
              },
              modifier = Modifier.testTag("output_copy_all_btn"),
            ) {
              Icon(Icons.Filled.ContentCopy, contentDescription = "Copy all output", tint = tokens.fgMuted, modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = onClearOutput, modifier = Modifier.testTag("output_clear_btn")) {
              Icon(Icons.Filled.DeleteSweep, contentDescription = "Clear output", tint = tokens.fgMuted, modifier = Modifier.size(17.dp))
            }
          }

          LazyColumn(
            state = outputListState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
          ) {
            items(state.outputLogs) { log ->
              val msgColor = when {
                log.level.contains("ERROR") -> tokens.error
                log.level.contains("WARN") -> tokens.warning
                log.level == "STDIN" || log.level == "INPUT" -> tokens.ansiBrightCyan
                else -> tokens.fg
              }
              Column(modifier = Modifier.padding(vertical = 2.dp)) {
                Text(
                  text = "[${log.timestamp}] [${log.level}] ${log.message}",
                  color = msgColor,
                  fontFamily = JetBrainsMonoFamily,
                  fontSize = 12.sp,
                )
                if (!log.stack.isNullOrBlank()) {
                  ClickableStackTraceText(
                    stackText = log.stack,
                    onFrameClick = { file, line -> onOpenProblem(file, line) },
                  )
                }
              }
            }
          }

          // Stdin Input Bar — visible ONLY while script is waiting for readline / stdin
          if (state.pendingStdinPrompt != null) {
            var stdinValue by remember(state.pendingStdinPrompt?.first) { mutableStateOf("") }
            HorizontalDivider(color = tokens.border, thickness = 1.dp)
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .background(tokens.bgSidebar)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("output_stdin_bar"),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(">", color = tokens.accent, fontFamily = JetBrainsMonoFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold)
              Spacer(modifier = Modifier.width(8.dp))
              Box(modifier = Modifier.weight(1f)) {
                if (stdinValue.isEmpty()) {
                  Text("Type input and press Send", color = tokens.fgMuted, fontSize = 12.sp)
                }
                BasicTextField(
                  value = stdinValue,
                  onValueChange = { stdinValue = it },
                  singleLine = true,
                  cursorBrush = SolidColor(tokens.accent),
                  textStyle = TextStyle(color = tokens.fgActive, fontFamily = JetBrainsMonoFamily, fontSize = 13.sp),
                  keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                  keyboardActions = KeyboardActions(
                    onSend = {
                      onSubmitRunnerStdin(stdinValue)
                      stdinValue = ""
                    },
                  ),
                  modifier = Modifier.fillMaxWidth().testTag("output_stdin_input"),
                )
              }
              IconButton(
                onClick = {
                  onSubmitRunnerStdin(stdinValue)
                  stdinValue = ""
                },
                modifier = Modifier.testTag("output_stdin_send"),
              ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send input", tint = tokens.accent, modifier = Modifier.size(18.dp))
              }
            }
          }
        }
      }
    }
  }
}

@Suppress("DEPRECATION")
@Composable
private fun ClickableStackTraceText(
  stackText: String,
  onFrameClick: (file: String, line: Int) -> Unit,
) {
  val tokens = TitanTheme.tokens
  val frameRegex = remember { Regex("([A-Za-z0-9_./-]+\\.[A-Za-z0-9]+):(\\d+)(?::\\d+)?") }
  val annotated = remember(stackText, tokens) {
    buildAnnotatedString {
      append(stackText)
      frameRegex.findAll(stackText).forEach { match ->
        val file = match.groupValues[1]
        val line = match.groupValues[2]
        addStyle(
          SpanStyle(color = tokens.info, textDecoration = TextDecoration.Underline),
          match.range.first,
          match.range.last + 1,
        )
        addStringAnnotation(
          tag = "STACK_LOC",
          annotation = "$file|$line",
          start = match.range.first,
          end = match.range.last + 1,
        )
      }
    }
  }

  ClickableText(
    text = annotated,
    style = TextStyle(color = tokens.fgMuted, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp),
    onClick = { offset ->
      annotated.getStringAnnotations("STACK_LOC", offset, offset).firstOrNull()?.let { ann ->
        val parts = ann.item.split('|')
        val file = parts.getOrNull(0) ?: return@let
        val line = parts.getOrNull(1)?.toIntOrNull() ?: 1
        onFrameClick(file, line)
      }
    },
    modifier = Modifier.padding(top = 2.dp),
  )
}

@Composable
private fun WorkbenchStatusBar(
  branch: String,
  errorCount: Int,
  warningCount: Int,
  activeTab: com.example.fs.EditorTab?,
  tabSize: Int,
  lastExitCode: Int?,
  toastMessage: String?,
  onErrorsClick: () -> Unit,
  onLineColClick: () -> Unit,
  onExitCodeClick: () -> Unit,
  onTerminalClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  val (line, col) = if (activeTab != null) offsetToLineCol(activeTab.content, activeTab.cursorIndex) else (1 to 1)

  Row(
    modifier = modifier
      .fillMaxWidth()
      .height(24.dp)
      .background(tokens.bgStatusBar)
      .padding(horizontal = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Text("⎇ $branch", color = tokens.fgStatusBar, fontSize = 11.sp, fontWeight = FontWeight.Medium)
      Text(
        text = "⊗ $errorCount  ⚠ $warningCount",
        color = tokens.fgStatusBar,
        fontSize = 11.sp,
        modifier = Modifier.clickable(onClick = onErrorsClick).testTag("status_problems"),
      )
      if (lastExitCode != null) {
        Text(
          text = "Exit: $lastExitCode",
          color = tokens.fgStatusBar,
          fontSize = 11.sp,
          fontWeight = FontWeight.SemiBold,
          modifier = Modifier.clickable(onClick = onExitCodeClick).testTag("status_exit_code"),
        )
      }
      if (toastMessage != null) {
        Text(toastMessage, color = tokens.fgStatusBar, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      if (activeTab != null) {
        Text(
          text = "Ln $line, Col $col",
          color = tokens.fgStatusBar,
          fontSize = 11.sp,
          modifier = Modifier.clickable(onClick = onLineColClick).testTag("status_ln_col"),
        )
        Text("Spaces: $tabSize", color = tokens.fgStatusBar, fontSize = 11.sp)
        Text("UTF-8", color = tokens.fgStatusBar, fontSize = 11.sp)
        Text(activeTab.language.displayName, color = tokens.fgStatusBar, fontSize = 11.sp)
      }
      Icon(
        imageVector = Icons.Filled.NotificationsNone,
        contentDescription = "Open Terminal",
        tint = tokens.fgStatusBar,
        modifier = Modifier.size(14.dp).clickable(onClick = onTerminalClick),
      )
    }
  }
}
