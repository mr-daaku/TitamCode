package com.example.workbench

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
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
import com.example.explorer.ExplorerSidebarView
import com.example.fs.CodeLanguage
import com.example.palette.CommandPaletteOverlay
import com.example.palette.GoToLineDialog
import com.example.palette.PaletteCommand
import com.example.run.HtmlPreviewDialog
import com.example.run.LanguageManagerView
import com.example.run.RunSidebarView
import com.example.run.SettingsSidebarView
import com.example.scm.ScmSidebarView
import com.example.search.SearchSidebarView
import com.example.settings.WorkspaceNavPosition
import com.example.terminal.TerminalPanelView
import com.example.ui.theme.TitanTheme
import com.example.ui.theme.TitanThemeId

@Composable
fun TitanWorkbenchScreen(viewModel: WorkbenchViewModel) {
  val state by viewModel.uiState.collectAsState()
  val settings by viewModel.settings.collectAsState()
  val tokens = TitanTheme.tokens
  val haptics = LocalHapticFeedback.current
  val context = LocalContext.current
  val projectName = state.activeProject?.name ?: "TitanCode"

  val importZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) viewModel.importZip(uri)
  }
  val exportZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
    if (uri != null) viewModel.exportZip(uri)
  }
  val openFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
    if (uri != null) viewModel.importDeviceFolder(uri)
  }
  val importPackLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) viewModel.importTitanPack(uri)
  }
  var pendingExportPackId by remember { mutableStateOf<String?>(null) }
  val exportPackLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
    val id = pendingExportPackId; pendingExportPackId = null
    if (uri != null && id != null) viewModel.exportTitanPack(id, uri)
  }
  val importThemeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) viewModel.importTerminalThemeJson(uri)
  }

  // Strict Back order: overlays -> Terminal -> Codebase -> Desktop
  BackHandler {
    when {
      state.doctorOpen -> viewModel.closeDoctor()
      state.htmlPreviewVisible -> viewModel.closeHtmlPreview()
      state.commandPaletteOpen -> viewModel.closeCommandPalette()
      state.goToLineOpen -> viewModel.setGoToLineOpen(false)
      state.findVisible -> viewModel.toggleFindBar()
      state.drawerOpen -> viewModel.setDrawerOpen(false)
      state.bottomPanelOpen -> viewModel.toggleBottomPanel()
      state.workspaceMainTab == WorkspaceMainTab.TERMINAL -> viewModel.setWorkspaceMainTab(WorkspaceMainTab.CODEBASE)
      else -> viewModel.returnToDesktop()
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
    val showSideBySideSplit = isWideLayout && settings.landscapeSplitView
    val drawerState = rememberDrawerState(if (state.drawerOpen) DrawerValue.Open else DrawerValue.Closed)

    LaunchedEffect(state.drawerOpen, isWideLayout) {
      if (!isWideLayout) {
        if (state.drawerOpen && !drawerState.isOpen) drawerState.open()
        else if (!state.drawerOpen && drawerState.isOpen) drawerState.close()
      }
    }
    LaunchedEffect(drawerState.isOpen) {
      if (!isWideLayout && drawerState.isOpen != state.drawerOpen) viewModel.setDrawerOpen(drawerState.isOpen)
    }

    val sidebarContent: @Composable () -> Unit = {
      Column(modifier = Modifier.fillMaxSize().background(tokens.bgSidebar)) {
        if (!isWideLayout) {
          Row(
            modifier = Modifier.fillMaxWidth().background(tokens.bgActivityBar).padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
          ) {
            ActivityTab.entries.forEach { tab ->
              val selected = state.activeSidebarTab == tab
              IconButton(
                onClick = { viewModel.selectActivityTab(tab, isWideLayout = true) },
                modifier = Modifier.testTag("drawer_activity_${tab.name}"),
              ) {
                Icon(activityTabIcon(tab), tab.label, tint = if (selected) tokens.accent else tokens.fgMuted, modifier = Modifier.size(19.dp))
              }
            }
          }
          HorizontalDivider(color = tokens.border)
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
          when (state.activeSidebarTab) {
            ActivityTab.EXPLORER -> ExplorerSidebarView(
              projectName = projectName,
              nodes = state.nodes,
              activeFilePath = state.activeTabPath,
              expandedDirs = state.expandedDirs,
              expandedOutlineFiles = state.expandedOutlineFiles,
              fileOutlines = state.fileOutlines,
              clipboardItem = state.treeClipboard,
              onToggleDirExpanded = { viewModel.toggleDirExpanded(it) },
              onExpandAll = { viewModel.expandAllDirs() },
              onCollapseAll = { viewModel.collapseAllDirs() },
              onExpandSubtree = { dir, expand -> viewModel.expandSubtreeDirs(dir, expand) },
              onToggleFileOutline = { viewModel.toggleFileOutline(it) },
              onOpenFile = { path, line -> viewModel.openFile(path, targetLine = line) },
              onCreateFile = { parent, name -> viewModel.createFile(parent, name) },
              onCreateFolder = { parent, name -> viewModel.createFolder(parent, name) },
              onRename = { path, newName -> viewModel.renameNode(path, newName) },
              onDuplicate = { viewModel.duplicateNode(it) },
              onDelete = { viewModel.deleteNode(it) },
              onCopyOrCut = { path, isCut -> viewModel.copyOrCutNode(path, isCut) },
              onPasteInto = { target, res -> viewModel.pasteIntoFolder(target, res) },
              onMove = { src, dst, res -> viewModel.moveNode(src, dst, res) },
              onImportZip = { importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed")) },
              onExportZip = { exportZipLauncher.launch("${projectName.replace(' ', '_')}.zip") },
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
              customRunMappings = settings.customRunMappings,
              onRunActiveFile = { viewModel.runActiveOrProject() },
              onRunHtml = { viewModel.runHtmlPreview(it) },
              onOpenTerminal = { viewModel.setWorkspaceMainTab(WorkspaceMainTab.TERMINAL) },
            )
            ActivityTab.EXTENSIONS -> LanguageManagerView(
              packs = state.languagePacks,
              wifiOnly = settings.downloadPacksWifiOnly,
              totalEstimatedMb = state.estimatedInstalledMb,
              onToggleWifiOnly = { v -> viewModel.updateSettings { it.copy(downloadPacksWifiOnly = v) } },
              onInstallPack = { viewModel.installLanguagePack(it) },
              onRemovePack = { viewModel.removeLanguagePack(it) },
              onImportTitanPack = { importPackLauncher.launch(arrayOf("*/*")) },
              onExportTitanPack = { id -> pendingExportPackId = id; exportPackLauncher.launch("$id.titanpack") },
            )
            ActivityTab.SETTINGS -> SettingsSidebarView(
              settings = settings,
              activeProjectName = projectName,
              projectEnvVars = state.activeProject?.envVars ?: emptyMap(),
              onUpdateSettings = { viewModel.updateSettings(it) },
              onUpdateProjectEnvVars = { viewModel.updateProjectEnvVars(it) },
              onOpenDoctor = { viewModel.openDoctor() },
              onOpenLanguages = { viewModel.selectActivityTab(ActivityTab.EXTENSIONS, isWideLayout) },
              onImportThemeJson = { importThemeLauncher.launch(arrayOf("application/json", "*/*")) },
            )
          }
        }
      }
    }

    val codebaseContent: @Composable (Modifier) -> Unit = { mod ->
      Column(modifier = mod) {
        val panelFraction = if (state.bottomPanelOpen) state.bottomPanelFraction.coerceIn(0.24f, 0.9f) else 0f
        val editorWeight = (1f - panelFraction).coerceAtLeast(0.01f)
        Column(modifier = Modifier.weight(editorWeight).fillMaxWidth()) {
          EditorTabsAndBreadcrumbs(
            tabs = state.tabs,
            activePath = state.activeTabPath,
            projectName = projectName,
            onSelectTab = { path ->
              if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              viewModel.selectTab(path)
            },
            onCloseTab = { viewModel.closeTab(it) },
            onCloseOthers = { viewModel.closeOtherTabs(it) },
            onCloseSaved = { viewModel.closeSavedTabs() },
            onBreadcrumbClick = { viewModel.openCommandPalette("@") },
            onToggleMaskEnv = { viewModel.toggleMaskEnv(it) },
          )
          AnimatedVisibility(visible = state.findVisible) {
            val activeTab = state.activeTab
            val matchCount = if (activeTab != null) {
              SyntaxHighlighter.findMatchRanges(activeTab.content, state.findQuery, state.findRegex, state.findCaseSensitive).size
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
        if (state.bottomPanelOpen) {
          ProblemsLogsPanel(
            state = state,
            onSelectTab = { viewModel.openBottomPanel(it) },
            onClose = { viewModel.toggleBottomPanel() },
            onClearLogs = { viewModel.clearLogs() },
            onOpenProblem = { path, line -> viewModel.openFile(path, targetLine = line) },
            modifier = Modifier.weight(panelFraction).fillMaxWidth(),
          )
        }
      }
    }

    val terminalContent: @Composable (Modifier) -> Unit = { mod ->
      TerminalPanelView(
        sessions = state.terminalSessions,
        activeSessionId = state.activeTerminalId,
        outputEvents = viewModel.terminalOutputEvents,
        settings = settings,
        onSelectSession = { viewModel.selectTerminalSession(it) },
        onNewSession = { profile -> viewModel.createTerminalSession(profile) },
        onRenameSession = { id, title -> viewModel.renameTerminalSession(id, title) },
        onDuplicateSession = { id -> viewModel.duplicateTerminalSession(id) },
        onRestartSession = { id -> viewModel.restartTerminalSession(id) },
        onKillSession = { id -> viewModel.killTerminalSession(id) },
        onResize = { c, r -> viewModel.resizeTerminals(c, r) },
        onFontSizeChanged = { sp -> viewModel.updateSettings { it.copy(terminalFontSizeSp = sp) } },
        onOpenDoctor = { viewModel.openDoctor() },
        onOpenUrl = { url ->
          runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        },
        onOpenFileLine = { path, line -> viewModel.openFile(path, targetLine = line) },
        onToggleComposeBar = { viewModel.updateSettings { it.copy(showComposeBar = !it.showComposeBar) } },
        onChangeTerminalTheme = { tid -> viewModel.updateSettings { it.copy(terminalThemeId = tid) } },
        modifier = mod,
      )
    }

    val workbenchCore: @Composable () -> Unit = {
      var tabletSidebarWidthDp by remember { mutableFloatStateOf(270f) }
      Column(modifier = Modifier.fillMaxSize()) {
        TopWorkbenchBar(
          projectName = projectName,
          activeFileName = state.activeTab?.name,
          isDirty = state.activeTab?.isDirty == true,
          onHomeClick = { viewModel.returnToDesktop() },
          onMenuClick = {
            if (isWideLayout) viewModel.selectActivityTab(state.activeSidebarTab, isWideLayout = true)
            else viewModel.setDrawerOpen(!state.drawerOpen)
          },
          onRunClick = { viewModel.runActiveOrProject() },
          onDoctorClick = { viewModel.openDoctor() },
          onProblemsToggle = { viewModel.toggleBottomPanel(BottomPanelTab.PROBLEMS) },
          onCommandPalette = { viewModel.openCommandPalette("") },
        )
        if (settings.workspaceNavPosition == WorkspaceNavPosition.TOP && !showSideBySideSplit) {
          HorizontalDivider(color = tokens.border)
          WorkspaceMainNavBar(state.workspaceMainTab, state.errorCount) { tab ->
            if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.setWorkspaceMainTab(tab)
          }
        }
        HorizontalDivider(color = tokens.border)
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
          if (isWideLayout) {
            LeftActivityRail(state.activeSidebarTab, state.desktopSidebarVisible) { tab ->
              viewModel.selectActivityTab(tab, isWideLayout = true)
            }
            if (state.desktopSidebarVisible) {
              Box(modifier = Modifier.width(tabletSidebarWidthDp.dp).fillMaxHeight()) { sidebarContent() }
              val density = LocalDensity.current
              Box(
                modifier = Modifier.width(6.dp).fillMaxHeight().background(tokens.border)
                  .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                      change.consume()
                      tabletSidebarWidthDp = (tabletSidebarWidthDp + with(density) { drag.x.toDp().value }).coerceIn(200f, 440f)
                    }
                  },
              )
            }
          }
          val mainMod = if (settings.swipeWorkspaceTabs && !showSideBySideSplit) {
            var swipeAccum by remember { mutableFloatStateOf(0f) }
            Modifier.weight(1f).fillMaxHeight().pointerInput(state.workspaceMainTab) {
              detectHorizontalDragGestures(
                onDragStart = { swipeAccum = 0f },
                onDragEnd = {
                  if (swipeAccum < -140f && state.workspaceMainTab == WorkspaceMainTab.CODEBASE) viewModel.setWorkspaceMainTab(WorkspaceMainTab.TERMINAL)
                  else if (swipeAccum > 140f && state.workspaceMainTab == WorkspaceMainTab.TERMINAL) viewModel.setWorkspaceMainTab(WorkspaceMainTab.CODEBASE)
                },
              ) { _, d -> swipeAccum += d }
            }
          } else Modifier.weight(1f).fillMaxHeight()

          if (showSideBySideSplit) {
            Row(modifier = mainMod) {
              codebaseContent(Modifier.weight(0.54f).fillMaxHeight())
              Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(tokens.border))
              terminalContent(Modifier.weight(0.46f).fillMaxHeight())
            }
          } else {
            Box(modifier = mainMod) {
              when (state.workspaceMainTab) {
                WorkspaceMainTab.CODEBASE -> codebaseContent(Modifier.fillMaxSize())
                WorkspaceMainTab.TERMINAL -> terminalContent(Modifier.fillMaxSize())
              }
            }
          }
        }
        if (settings.workspaceNavPosition == WorkspaceNavPosition.BOTTOM && !showSideBySideSplit) {
          HorizontalDivider(color = tokens.border)
          WorkspaceMainNavBar(state.workspaceMainTab, state.errorCount) { tab ->
            if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            viewModel.setWorkspaceMainTab(tab)
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth().background(tokens.bgStatusBar).navigationBarsPadding().padding(horizontal = 10.dp, vertical = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = state.statusToast ?: "⎇ ${state.gitBranch} · ${state.errorCount}E ${state.warningCount}W",
            color = tokens.fgStatusBar,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).clickable { viewModel.openBottomPanel(BottomPanelTab.PROBLEMS) },
          )
          Text(
            text = "${state.terminalSessions.size} term · Doctor",
            color = tokens.fgStatusBar,
            fontSize = 11.sp,
            modifier = Modifier.clickable { viewModel.openDoctor() },
          )
        }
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
            modifier = Modifier.fillMaxWidth(0.84f),
            drawerContainerColor = tokens.bgSidebar,
            windowInsets = WindowInsets(0, 0, 0, 0),
          ) { sidebarContent() }
        },
        content = workbenchCore,
      )
    }

    if (state.commandPaletteOpen) {
      val activeTab = state.activeTab
      val symbols = remember(activeTab?.content, activeTab?.language, activeTab?.isDotenv) {
        if (activeTab != null) SymbolExtractor.extract(activeTab.content, if (activeTab.isDotenv) CodeLanguage.DOTENV else activeTab.language)
        else emptyList()
      }
      val commands = remember(state.activeTabPath) {
        listOf(
          PaletteCommand("home", "Projects: Return to Desktop", "Switch or create another project") { viewModel.returnToDesktop() },
          PaletteCommand("save", "File: Save", "Write active file", "Ctrl+S") { viewModel.saveActiveFile() },
          PaletteCommand("find", "Edit: Find & Replace", "Toggle find bar", "Ctrl+F") { viewModel.toggleFindBar() },
          PaletteCommand("goto", "Go: Go to Line...", "Jump to line", "Ctrl+G") { viewModel.setGoToLineOpen(true) },
          PaletteCommand("term", "View: Open Terminal", "Switch to Linux PTY terminal") { viewModel.setWorkspaceMainTab(WorkspaceMainTab.TERMINAL) },
          PaletteCommand("code", "View: Open Codebase", "Switch to editor") { viewModel.setWorkspaceMainTab(WorkspaceMainTab.CODEBASE) },
          PaletteCommand("run", "Run: Execute Active File", "Run in visible terminal or preview") { viewModel.runActiveOrProject() },
          PaletteCommand("doctor", "Runtime: Open Doctor", "Diagnostics & Keep Alive guide") { viewModel.openDoctor() },
          PaletteCommand("wrap", "View: Toggle Word Wrap", "Wrap long lines") { viewModel.updateSettings { it.copy(wordWrap = !it.wordWrap) } },
          PaletteCommand("dark", "Theme: Dark+", "Switch to Dark+") { viewModel.updateSettings { it.copy(themeId = TitanThemeId.DARK_PLUS) } },
          PaletteCommand("light", "Theme: Light+", "Switch to Light+") { viewModel.updateSettings { it.copy(themeId = TitanThemeId.LIGHT_PLUS) } },
        )
      }
      CommandPaletteOverlay(state.commandPaletteInitialQuery, state.nodes, symbols, commands, { viewModel.openFile(it) }, { viewModel.jumpToLine(it) }) {
        viewModel.closeCommandPalette()
      }
    }

    if (state.goToLineOpen && state.activeTab != null) {
      GoToLineDialog(state.activeTab?.content?.count { it == '\n' }?.plus(1) ?: 1, { viewModel.setGoToLineOpen(false) }, { viewModel.jumpToLine(it) })
    }

    if (state.htmlPreviewVisible) {
      HtmlPreviewDialog(state.htmlPreviewTitle, state.htmlPreviewContent, viewModel.workspaceRepo.workspaceRoot, { lvl, msg -> viewModel.appendLog(lvl, msg) }) {
        viewModel.closeHtmlPreview()
      }
    }

    state.installPackPrompt?.let { (pack, filePath) ->
      AlertDialog(
        onDismissRequest = { viewModel.dismissInstallPackPrompt() },
        containerColor = tokens.bgSidebar,
        title = { Text("Install ${pack.name}?", color = tokens.fgActive, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = { Text("Running $filePath requires ${pack.name} (${pack.estimatedSizeLabel}). Install it inside the Linux terminal now?", color = tokens.fgMuted, fontSize = 13.sp) },
        confirmButton = {
          TextButton(onClick = { viewModel.installLanguagePack(pack.id, autoRunFileAfter = filePath) }) {
            Text("Install & Run", color = tokens.accent, fontWeight = FontWeight.SemiBold)
          }
        },
        dismissButton = {
          TextButton(onClick = { viewModel.dismissInstallPackPrompt() }) { Text("Cancel", color = tokens.fgMuted) }
        },
      )
    }
  }
}

@Composable
private fun TopWorkbenchBar(
  projectName: String, activeFileName: String?, isDirty: Boolean,
  onHomeClick: () -> Unit, onMenuClick: () -> Unit, onRunClick: () -> Unit,
  onDoctorClick: () -> Unit, onProblemsToggle: () -> Unit, onCommandPalette: () -> Unit,
) {
  val tokens = TitanTheme.tokens
  Row(modifier = Modifier.fillMaxWidth().height(48.dp).background(tokens.bgTitleBar).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(onClick = onHomeClick, modifier = Modifier.testTag("topbar_home")) { Icon(Icons.Filled.Home, "Projects", tint = tokens.fgActive, modifier = Modifier.size(20.dp)) }
    IconButton(onClick = onMenuClick, modifier = Modifier.testTag("topbar_menu")) { Icon(Icons.Filled.Menu, "Sidebar", tint = tokens.fgActive, modifier = Modifier.size(20.dp)) }
    Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
      Text(activeFileName?.let { if (isDirty) "$it ●" else it } ?: projectName, color = tokens.fgActive, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
      if (activeFileName != null) Text(projectName, color = tokens.fgMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    IconButton(onClick = onRunClick, modifier = Modifier.testTag("topbar_run")) { Icon(Icons.Filled.PlayArrow, "Run file in Terminal", tint = tokens.ansiBrightGreen, modifier = Modifier.size(22.dp)) }
    IconButton(onClick = onDoctorClick, modifier = Modifier.testTag("topbar_doctor")) { Icon(Icons.Filled.HealthAndSafety, "Runtime Doctor", tint = tokens.fg, modifier = Modifier.size(19.dp)) }
    IconButton(onClick = onProblemsToggle, modifier = Modifier.testTag("topbar_problems")) { Icon(Icons.Filled.BugReport, "Problems", tint = tokens.fg, modifier = Modifier.size(19.dp)) }
    Box(
      modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(4.dp)).background(tokens.bgInput).border(1.dp, tokens.border, RoundedCornerShape(4.dp)).clickable(onClick = onCommandPalette).padding(horizontal = 10.dp, vertical = 6.dp).testTag("topbar_palette"),
      contentAlignment = Alignment.Center,
    ) { Text("⌘P", color = tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
  }
}

@Composable
private fun WorkspaceMainNavBar(activeTab: WorkspaceMainTab, errorCount: Int, onSelectTab: (WorkspaceMainTab) -> Unit) {
  val tokens = TitanTheme.tokens
  Row(modifier = Modifier.fillMaxWidth().height(48.dp).background(tokens.bgActivityBar).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    WorkspaceMainTab.entries.forEach { tab ->
      val selected = activeTab == tab
      Row(
        modifier = Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(6.dp)).background(if (selected) tokens.accent.copy(alpha = 0.22f) else tokens.bgSidebar).border(1.dp, if (selected) tokens.accent else tokens.border, RoundedCornerShape(6.dp)).clickable { onSelectTab(tab) }.testTag("workspace_tab_${tab.name}"),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(if (tab == WorkspaceMainTab.CODEBASE) Icons.Filled.Code else Icons.Filled.Terminal, null, tint = if (selected) tokens.accent else tokens.fgMuted, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(tab.label, color = if (selected) tokens.fgActive else tokens.fgMuted, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        if (tab == WorkspaceMainTab.CODEBASE && errorCount > 0) {
          Spacer(Modifier.width(6.dp))
          Text("($errorCount)", color = tokens.error, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
      }
    }
  }
}

@Composable
private fun LeftActivityRail(activeTab: ActivityTab, sidebarVisible: Boolean, onSelectTab: (ActivityTab) -> Unit) {
  val tokens = TitanTheme.tokens
  Column(modifier = Modifier.width(52.dp).fillMaxHeight().background(tokens.bgActivityBar).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    ActivityTab.entries.forEach { tab ->
      val selected = sidebarVisible && activeTab == tab
      Row(verticalAlignment = Alignment.CenterVertically) {
        if (selected) Box(modifier = Modifier.width(2.dp).height(28.dp).background(tokens.accent)) else Spacer(Modifier.width(2.dp))
        IconButton(onClick = { onSelectTab(tab) }, modifier = Modifier.testTag("rail_${tab.name}")) {
          Icon(activityTabIcon(tab), tab.label, tint = if (selected) tokens.fgActive else tokens.fgMuted, modifier = Modifier.size(22.dp))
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
private fun ProblemsLogsPanel(
  state: WorkbenchUiState, onSelectTab: (BottomPanelTab) -> Unit, onClose: () -> Unit,
  onClearLogs: () -> Unit, onOpenProblem: (String, Int) -> Unit, modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  Column(modifier = modifier.background(tokens.bgPanel)) {
    Row(modifier = Modifier.fillMaxWidth().background(tokens.bgSidebar).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
      Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BottomPanelTab.entries.forEach { tab ->
          val active = state.bottomPanelTab == tab
          Text(
            text = if (tab == BottomPanelTab.PROBLEMS) "PROBLEMS (${state.diagnostics.size})" else "LOGS",
            color = if (active) tokens.fgActive else tokens.fgMuted,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.minimumInteractiveComponentSize().clickable { onSelectTab(tab) }.padding(horizontal = 4.dp, vertical = 10.dp),
          )
        }
      }
      if (state.bottomPanelTab == BottomPanelTab.LOGS) {
        IconButton(onClick = onClearLogs) { Icon(Icons.Filled.DeleteSweep, "Clear logs", tint = tokens.fgMuted, modifier = Modifier.size(16.dp)) }
      }
      IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close panel", tint = tokens.fgMuted, modifier = Modifier.size(16.dp)) }
    }
    HorizontalDivider(color = tokens.border)
    if (state.bottomPanelTab == BottomPanelTab.PROBLEMS) {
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
          Row(modifier = Modifier.fillMaxWidth().clickable { onOpenProblem(diag.filePath, diag.line) }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, diag.severity.name, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Column {
              Text(diag.message, color = tokens.fg, fontSize = 12.sp)
              Text("${diag.filePath} [${diag.line}, ${diag.column}]", color = tokens.fgMuted, fontSize = 11.sp)
            }
          }
        }
      }
    } else {
      LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
        items(state.logs) { log ->
          Text("[${log.timestamp}] [${log.level}] ${log.message}", color = tokens.fgMuted, fontSize = 11.sp)
        }
      }
    }
  }
}
