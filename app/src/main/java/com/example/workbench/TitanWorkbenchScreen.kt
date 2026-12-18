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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.material.icons.filled.Terminal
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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

  val importZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) viewModel.importZip(uri)
  }
  val exportZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
    if (uri != null) viewModel.exportZip(uri)
  }
  val openFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
    if (uri != null) viewModel.importDeviceFolder(uri)
  }

  // Handle system Back cleanly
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
        // Top Bar (44dp+ touch-safe)
        TopWorkbenchBar(
          activeFileName = state.activeTab?.name ?: "TitanCode",
          isDirty = state.activeTab?.isDirty == true,
          onMenuClick = {
            if (isWideLayout) {
              viewModel.selectActivityTab(state.activeSidebarTab, isWideLayout = true)
            } else {
              viewModel.setDrawerOpen(!state.drawerOpen)
            }
          },
          onRunClick = { viewModel.runActiveOrProject() },
          onTerminalToggle = { viewModel.toggleBottomPanel() },
          onCommandPalette = { viewModel.openCommandPalette("") },
        )

        HorizontalDivider(color = tokens.border, thickness = 1.dp)

        // Middle Area (Desktop Left Activity Bar + Sidebar + Editor + Bottom Panel)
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
              // Resizable sidebar divider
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

          // Main Editor + Bottom Panel Stack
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
                onOpenProblem = { path, line -> viewModel.openFile(path, targetLine = line) },
                onClearOutput = { viewModel.clearOutput() },
                settings = settings,
                modifier = Modifier.weight(panelFraction.coerceAtLeast(0.28f)).fillMaxWidth(),
              )
            }
          }
        }

        // Phone Bottom Activity Bar (52dp + navigationBarsPadding)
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

        // Status Bar (22dp, blue)
        WorkbenchStatusBar(
          branch = state.gitBranch,
          errorCount = state.errorCount,
          warningCount = state.warningCount,
          activeTab = state.activeTab,
          tabSize = settings.tabSize,
          toastMessage = state.statusToast,
          onErrorsClick = { viewModel.openBottomPanel(BottomPanelTab.PROBLEMS) },
          onLineColClick = { if (state.activeTab != null) viewModel.setGoToLineOpen(true) },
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
          PaletteCommand("run", "Run: Execute Active File / Preview", "Preview HTML or run JS") { viewModel.runActiveOrProject() },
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
  onMenuClick: () -> Unit,
  onRunClick: () -> Unit,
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
    IconButton(onClick = onRunClick, modifier = Modifier.testTag("topbar_run")) {
      Icon(Icons.Filled.PlayArrow, contentDescription = "Run active file", tint = tokens.ansiBrightGreen, modifier = Modifier.size(22.dp))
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
  onOpenProblem: (String, Int) -> Unit,
  onClearOutput: () -> Unit,
  settings: com.example.settings.TitanSettings,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  Column(modifier = modifier.background(tokens.bgPanel)) {
    // Draggable handle + snap controls (30% / 60% / 100%)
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

    // Panel Tabs Header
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
          LazyColumn(modifier = Modifier.fillMaxSize()) {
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
        Column(modifier = Modifier.fillMaxSize()) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.End,
          ) {
            Text(
              text = "Clear Output",
              color = tokens.accent,
              fontSize = 11.sp,
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .clickable(onClick = onClearOutput)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
          LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
            items(state.outputLogs) { log ->
              Text(
                text = "[${log.timestamp}] [${log.level}] ${log.message}",
                color = if (log.level.contains("ERROR")) tokens.error else tokens.fg,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 2.dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun WorkbenchStatusBar(
  branch: String,
  errorCount: Int,
  warningCount: Int,
  activeTab: com.example.fs.EditorTab?,
  tabSize: Int,
  toastMessage: String?,
  onErrorsClick: () -> Unit,
  onLineColClick: () -> Unit,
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
