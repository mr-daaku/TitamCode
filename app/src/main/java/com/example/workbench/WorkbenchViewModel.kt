package com.example.workbench

import android.app.Application
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.editor.DiagnosticItem
import com.example.editor.DiagnosticSeverity
import com.example.editor.DiagnosticsAnalyzer
import com.example.editor.SyntaxHighlighter
import com.example.editor.lineToOffset
import com.example.fs.CodeLanguage
import com.example.fs.EditorTab
import com.example.fs.FsNode
import com.example.fs.WorkspaceRepository
import com.example.settings.SettingsRepository
import com.example.settings.TerminalBackendType
import com.example.settings.TitanSettings
import com.example.terminal.LocalShellBackend
import com.example.terminal.PtyWebSocketBackend
import com.example.terminal.TerminalBackend
import com.example.terminal.TerminalSession
import com.example.terminal.TermuxBridgeBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class ActivityTab(val label: String) {
  EXPLORER("Explorer"),
  SEARCH("Search"),
  SCM("Source Control"),
  RUN("Run & Debug"),
  EXTENSIONS("Extensions"),
  SETTINGS("Settings"),
}

enum class BottomPanelTab(val label: String) {
  TERMINAL("TERMINAL"),
  PROBLEMS("PROBLEMS"),
  OUTPUT("OUTPUT"),
}

data class SearchMatchLine(
  val line: Int,
  val preview: String,
)

data class SearchFileResult(
  val path: String,
  val matches: List<SearchMatchLine>,
)

data class ScmFileChange(
  val path: String,
  val status: String, // "M" or "A"
  val oldContent: String,
  val newContent: String,
)

data class LocalCommit(
  val id: String,
  val message: String,
  val timestamp: String,
  val fileCount: Int,
)

data class OutputLogEntry(
  val timestamp: String,
  val level: String,
  val message: String,
)

data class WorkbenchUiState(
  val nodes: List<FsNode> = emptyList(),
  val tabs: List<EditorTab> = emptyList(),
  val activeTabPath: String? = null,
  val activeSidebarTab: ActivityTab = ActivityTab.EXPLORER,
  val drawerOpen: Boolean = false,
  val desktopSidebarVisible: Boolean = true,
  val bottomPanelOpen: Boolean = false,
  val bottomPanelTab: BottomPanelTab = BottomPanelTab.TERMINAL,
  val bottomPanelFraction: Float = 0.42f,
  val findVisible: Boolean = false,
  val findShowReplace: Boolean = false,
  val findQuery: String = "",
  val replaceText: String = "",
  val findRegex: Boolean = false,
  val findCaseSensitive: Boolean = false,
  val activeMatchIndex: Int = 0,
  val commandPaletteOpen: Boolean = false,
  val commandPaletteInitialQuery: String = "",
  val goToLineOpen: Boolean = false,
  val scrollToLineRequest: Pair<Int, Long>? = null,
  val diagnostics: List<DiagnosticItem> = emptyList(),
  val outputLogs: List<OutputLogEntry> = emptyList(),
  val searchResults: List<SearchFileResult> = emptyList(),
  val scmChanges: List<ScmFileChange> = emptyList(),
  val stagedPaths: Set<String> = emptySet(),
  val commitHistory: List<LocalCommit> = emptyList(),
  val gitBranch: String = "main",
  val terminalSessions: List<TerminalSession> = emptyList(),
  val activeTerminalId: String? = null,
  val terminalSplit: Boolean = false,
  val htmlPreviewVisible: Boolean = false,
  val htmlPreviewTitle: String = "Preview",
  val htmlPreviewContent: String = "",
  val statusToast: String? = null,
) {
  val activeTab: EditorTab?
    get() = tabs.firstOrNull { it.path == activeTabPath }

  val errorCount: Int
    get() = diagnostics.count { it.severity == DiagnosticSeverity.ERROR }

  val warningCount: Int
    get() = diagnostics.count { it.severity == DiagnosticSeverity.WARNING }
}

class WorkbenchViewModel(application: Application) : AndroidViewModel(application) {

  val workspaceRepo = WorkspaceRepository(application)
  private val settingsRepo = SettingsRepository(application)

  val settings: StateFlow<TitanSettings> = settingsRepo.settingsFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, TitanSettings())

  private val _uiState = MutableStateFlow(WorkbenchUiState())
  val uiState: StateFlow<WorkbenchUiState> = _uiState.asStateFlow()

  private var autoSaveJob: Job? = null
  private var toastJob: Job? = null
  private var terminalCounter = 1

  init {
    viewModelScope.launch {
      workspaceRepo.ensureSeededWorkspace()
      val initialSettings = settingsRepo.settingsFlow.first()
      refreshWorkspaceTree()
      openFile("src/app.js", closeDrawer = false)
      createTerminalSession(initialSettings)
      appendOutput("INFO", "TitanCode v${com.example.BuildConfig.TITAN_VERSION} workspace ready")
    }
  }

  fun updateSettings(transform: (TitanSettings) -> TitanSettings) {
    viewModelScope.launch {
      settingsRepo.update(transform)
    }
  }

  fun refreshWorkspaceTree() {
    viewModelScope.launch {
      val nodes = workspaceRepo.listAllNodes()
      _uiState.update { it.copy(nodes = nodes) }
      refreshDiagnosticsAndScm(nodes)
    }
  }

  private fun refreshDiagnosticsAndScm(nodes: List<FsNode>) {
    viewModelScope.launch(Dispatchers.IO) {
      val allDiagnostics = mutableListOf<DiagnosticItem>()
      val changes = mutableListOf<ScmFileChange>()
      val openTabsByPath = _uiState.value.tabs.associateBy { it.path }

      for (node in nodes.filter { !it.isDirectory }.take(60)) {
        val currentText = openTabsByPath[node.path]?.content ?: workspaceRepo.readFile(node.path)
        allDiagnostics.addAll(DiagnosticsAnalyzer.analyze(node.path, currentText, node.language))
        val baseline = workspaceRepo.readBaselineFile(node.path)
        if (baseline == null) {
          changes.add(ScmFileChange(node.path, "A", "", currentText))
        } else if (baseline != currentText) {
          changes.add(ScmFileChange(node.path, "M", baseline, currentText))
        }
      }

      _uiState.update {
        it.copy(
          diagnostics = allDiagnostics,
          scmChanges = changes,
        )
      }
    }
  }

  fun openFile(path: String, targetLine: Int? = null, closeDrawer: Boolean = true) {
    viewModelScope.launch {
      val existing = _uiState.value.tabs.firstOrNull { it.path == path }
      if (existing != null) {
        val offset = targetLine?.let { lineToOffset(existing.content, it) } ?: existing.cursorIndex
        _uiState.update { state ->
          state.copy(
            activeTabPath = path,
            drawerOpen = if (closeDrawer) false else state.drawerOpen,
            tabs = state.tabs.map { if (it.path == path && targetLine != null) it.copy(cursorIndex = offset, selectionEnd = offset) else it },
            scrollToLineRequest = targetLine?.let { it to System.nanoTime() },
          )
        }
        return@launch
      }

      val content = workspaceRepo.readFile(path)
      val name = path.substringAfterLast('/')
      val offset = targetLine?.let { lineToOffset(content, it) } ?: 0
      val newTab = EditorTab(
        path = path,
        name = name,
        content = content,
        savedContent = content,
        cursorIndex = offset,
        selectionEnd = offset,
      )
      _uiState.update { state ->
        state.copy(
          tabs = state.tabs + newTab,
          activeTabPath = path,
          drawerOpen = if (closeDrawer) false else state.drawerOpen,
          scrollToLineRequest = targetLine?.let { it to System.nanoTime() },
        )
      }
    }
  }

  fun selectTab(path: String) {
    _uiState.update { it.copy(activeTabPath = path, activeMatchIndex = 0) }
  }

  fun closeTab(path: String) {
    _uiState.update { state ->
      val idx = state.tabs.indexOfFirst { it.path == path }
      val remaining = state.tabs.filterNot { it.path == path }
      val nextActive = when {
        state.activeTabPath != path -> state.activeTabPath
        remaining.isEmpty() -> null
        else -> remaining[idx.coerceAtMost(remaining.lastIndex)].path
      }
      state.copy(tabs = remaining, activeTabPath = nextActive)
    }
  }

  fun closeOtherTabs(keepPath: String) {
    _uiState.update { state ->
      state.copy(
        tabs = state.tabs.filter { it.path == keepPath },
        activeTabPath = keepPath,
      )
    }
  }

  fun closeSavedTabs() {
    _uiState.update { state ->
      val remaining = state.tabs.filter { it.isDirty }
      val nextActive = if (remaining.any { it.path == state.activeTabPath }) state.activeTabPath else remaining.firstOrNull()?.path
      state.copy(tabs = remaining, activeTabPath = nextActive)
    }
  }

  fun onEditorContentChange(newText: String, cursor: Int, selectionEnd: Int) {
    val activePath = _uiState.value.activeTabPath ?: return
    _uiState.update { state ->
      state.copy(
        tabs = state.tabs.map { tab ->
          if (tab.path == activePath) {
            val nextUndo = if (tab.content != newText) (tab.undoStack + tab.content).takeLast(60) else tab.undoStack
            tab.copy(
              content = newText,
              cursorIndex = cursor,
              selectionEnd = selectionEnd,
              undoStack = nextUndo,
              redoStack = if (tab.content != newText) emptyList() else tab.redoStack,
            )
          } else tab
        }
      )
    }
    scheduleAutoSaveAndAnalysis(activePath, newText)
  }

  fun onEditorCursorChange(cursor: Int, selectionEnd: Int) {
    val activePath = _uiState.value.activeTabPath ?: return
    _uiState.update { state ->
      state.copy(
        tabs = state.tabs.map { tab ->
          if (tab.path == activePath) tab.copy(cursorIndex = cursor, selectionEnd = selectionEnd) else tab
        }
      )
    }
  }

  private fun scheduleAutoSaveAndAnalysis(path: String, content: String) {
    autoSaveJob?.cancel()
    autoSaveJob = viewModelScope.launch {
      delay(350)
      if (settings.value.autoSave) {
        workspaceRepo.writeFile(path, content)
        _uiState.update { state ->
          state.copy(
            tabs = state.tabs.map { if (it.path == path && it.content == content) it.copy(savedContent = content) else it }
          )
        }
      }
      refreshDiagnosticsAndScm(_uiState.value.nodes)
    }
  }

  fun saveActiveFile() {
    val tab = _uiState.value.activeTab ?: return
    viewModelScope.launch {
      workspaceRepo.writeFile(tab.path, tab.content)
      _uiState.update { state ->
        state.copy(
          tabs = state.tabs.map { if (it.path == tab.path) it.copy(savedContent = tab.content) else it }
        )
      }
      refreshDiagnosticsAndScm(_uiState.value.nodes)
      showToast("Saved ${tab.name}")
    }
  }

  fun undoActiveTab() {
    val tab = _uiState.value.activeTab ?: return
    val prev = tab.undoStack.lastOrNull() ?: return
    _uiState.update { state ->
      state.copy(
        tabs = state.tabs.map {
          if (it.path == tab.path) {
            it.copy(
              content = prev,
              cursorIndex = prev.length.coerceAtMost(it.cursorIndex),
              selectionEnd = prev.length.coerceAtMost(it.cursorIndex),
              undoStack = it.undoStack.dropLast(1),
              redoStack = (it.redoStack + it.content).takeLast(60),
            )
          } else it
        }
      )
    }
    scheduleAutoSaveAndAnalysis(tab.path, prev)
  }

  fun redoActiveTab() {
    val tab = _uiState.value.activeTab ?: return
    val next = tab.redoStack.lastOrNull() ?: return
    _uiState.update { state ->
      state.copy(
        tabs = state.tabs.map {
          if (it.path == tab.path) {
            it.copy(
              content = next,
              cursorIndex = next.length.coerceAtMost(it.cursorIndex),
              selectionEnd = next.length.coerceAtMost(it.cursorIndex),
              undoStack = (it.undoStack + it.content).takeLast(60),
              redoStack = it.redoStack.dropLast(1),
            )
          } else it
        }
      )
    }
    scheduleAutoSaveAndAnalysis(tab.path, next)
  }

  fun toggleFoldLine(line: Int) {
    val tab = _uiState.value.activeTab ?: return
    _uiState.update { state ->
      state.copy(
        tabs = state.tabs.map {
          if (it.path == tab.path) {
            val next = if (line in it.foldedLines) it.foldedLines - line else it.foldedLines + line
            it.copy(foldedLines = next)
          } else it
        }
      )
    }
  }

  fun selectActivityTab(tab: ActivityTab, isWideLayout: Boolean) {
    _uiState.update { state ->
      if (isWideLayout) {
        val nextVisible = if (state.activeSidebarTab == tab) !state.desktopSidebarVisible else true
        state.copy(activeSidebarTab = tab, desktopSidebarVisible = nextVisible)
      } else {
        val nextOpen = if (state.activeSidebarTab == tab) !state.drawerOpen else true
        state.copy(activeSidebarTab = tab, drawerOpen = nextOpen)
      }
    }
  }

  fun setDrawerOpen(open: Boolean) {
    _uiState.update { it.copy(drawerOpen = open) }
  }

  fun openBottomPanel(tab: BottomPanelTab, fraction: Float? = null) {
    _uiState.update {
      it.copy(
        bottomPanelOpen = true,
        bottomPanelTab = tab,
        bottomPanelFraction = fraction ?: it.bottomPanelFraction,
      )
    }
  }

  fun toggleBottomPanel() {
    _uiState.update { it.copy(bottomPanelOpen = !it.bottomPanelOpen) }
  }

  fun setBottomPanelFraction(fraction: Float) {
    _uiState.update { it.copy(bottomPanelFraction = fraction.coerceIn(0.28f, 1.0f)) }
  }

  // Find & Replace
  fun toggleFindBar() {
    _uiState.update { it.copy(findVisible = !it.findVisible, activeMatchIndex = 0) }
  }

  fun setFindQuery(q: String) {
    _uiState.update { it.copy(findQuery = q, activeMatchIndex = 0) }
  }

  fun setReplaceText(r: String) {
    _uiState.update { it.copy(replaceText = r) }
  }

  fun toggleFindRegex() {
    _uiState.update { it.copy(findRegex = !it.findRegex, activeMatchIndex = 0) }
  }

  fun toggleFindCase() {
    _uiState.update { it.copy(findCaseSensitive = !it.findCaseSensitive, activeMatchIndex = 0) }
  }

  fun toggleFindShowReplace() {
    _uiState.update { it.copy(findShowReplace = !it.findShowReplace) }
  }

  fun navigateFindMatch(delta: Int) {
    val state = _uiState.value
    val tab = state.activeTab ?: return
    val matches = SyntaxHighlighter.findMatchRanges(tab.content, state.findQuery, state.findRegex, state.findCaseSensitive)
    if (matches.isEmpty()) return
    val nextIdx = (state.activeMatchIndex + delta).mod(matches.size)
    val matchPos = matches[nextIdx].first
    val (line, _) = com.example.editor.offsetToLineCol(tab.content, matchPos)
    _uiState.update {
      it.copy(
        activeMatchIndex = nextIdx,
        scrollToLineRequest = line to System.nanoTime(),
      )
    }
  }

  fun replaceCurrentMatch() {
    val state = _uiState.value
    val tab = state.activeTab ?: return
    val matches = SyntaxHighlighter.findMatchRanges(tab.content, state.findQuery, state.findRegex, state.findCaseSensitive)
    if (matches.isEmpty()) return
    val idx = state.activeMatchIndex.coerceIn(0, matches.lastIndex)
    val range = matches[idx]
    val updated = tab.content.replaceRange(range.first, range.last + 1, state.replaceText)
    val nextCursor = range.first + state.replaceText.length
    onEditorContentChange(updated, nextCursor, nextCursor)
  }

  fun replaceAllMatches() {
    val state = _uiState.value
    val tab = state.activeTab ?: return
    if (state.findQuery.isEmpty()) return
    val options = if (state.findCaseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
    val regex = runCatching {
      if (state.findRegex) Regex(state.findQuery, options) else Regex(Regex.escape(state.findQuery), options)
    }.getOrNull() ?: return
    val updated = regex.replace(tab.content, Regex.escapeReplacement(state.replaceText))
    onEditorContentChange(updated, tab.cursorIndex.coerceAtMost(updated.length), tab.cursorIndex.coerceAtMost(updated.length))
  }

  // Command Palette & Go To Line
  fun openCommandPalette(initialQuery: String = "") {
    _uiState.update { it.copy(commandPaletteOpen = true, commandPaletteInitialQuery = initialQuery) }
  }

  fun closeCommandPalette() {
    _uiState.update { it.copy(commandPaletteOpen = false) }
  }

  fun setGoToLineOpen(open: Boolean) {
    _uiState.update { it.copy(goToLineOpen = open) }
  }

  fun jumpToLine(line: Int) {
    val tab = _uiState.value.activeTab ?: return
    val safeLine = line.coerceAtLeast(1)
    val offset = lineToOffset(tab.content, safeLine)
    _uiState.update { state ->
      state.copy(
        goToLineOpen = false,
        tabs = state.tabs.map { if (it.path == tab.path) it.copy(cursorIndex = offset, selectionEnd = offset) else it },
        scrollToLineRequest = safeLine to System.nanoTime(),
      )
    }
  }

  // Workspace File Operations
  fun createFile(parentPath: String, name: String) {
    viewModelScope.launch {
      runCatching { workspaceRepo.createFile(parentPath, name) }
        .onSuccess { node ->
          refreshWorkspaceTree()
          openFile(node.path)
          showToast("Created ${node.name}")
        }
        .onFailure { showToast("Error: ${it.message}") }
    }
  }

  fun createFolder(parentPath: String, name: String) {
    viewModelScope.launch {
      runCatching { workspaceRepo.createFolder(parentPath, name) }
        .onSuccess {
          refreshWorkspaceTree()
          showToast("Created folder ${it.name}")
        }
        .onFailure { showToast("Error: ${it.message}") }
    }
  }

  fun renameNode(path: String, newName: String) {
    viewModelScope.launch {
      runCatching { workspaceRepo.rename(path, newName) }
        .onSuccess { newPath ->
          _uiState.update { state ->
            state.copy(
              tabs = state.tabs.map {
                if (it.path == path) it.copy(path = newPath, name = newPath.substringAfterLast('/')) else it
              },
              activeTabPath = if (state.activeTabPath == path) newPath else state.activeTabPath,
            )
          }
          refreshWorkspaceTree()
          showToast("Renamed to $newName")
        }
        .onFailure { showToast("Rename failed: ${it.message}") }
    }
  }

  fun duplicateNode(path: String) {
    viewModelScope.launch {
      runCatching { workspaceRepo.duplicate(path) }
        .onSuccess { node ->
          refreshWorkspaceTree()
          if (!node.isDirectory) openFile(node.path, closeDrawer = false)
          showToast("Duplicated ${node.name}")
        }
        .onFailure { showToast("Error: ${it.message}") }
    }
  }

  fun deleteNode(path: String) {
    viewModelScope.launch {
      workspaceRepo.delete(path)
      _uiState.update { state ->
        val remaining = state.tabs.filterNot { it.path == path || it.path.startsWith("$path/") }
        val nextActive = if (remaining.any { it.path == state.activeTabPath }) state.activeTabPath else remaining.firstOrNull()?.path
        state.copy(tabs = remaining, activeTabPath = nextActive)
      }
      refreshWorkspaceTree()
      showToast("Deleted ${path.substringAfterLast('/')}")
    }
  }

  fun moveNode(sourcePath: String, targetFolderPath: String) {
    viewModelScope.launch {
      runCatching { workspaceRepo.move(sourcePath, targetFolderPath) }
        .onSuccess { newPath ->
          _uiState.update { state ->
            state.copy(
              tabs = state.tabs.map {
                if (it.path == sourcePath) it.copy(path = newPath, name = newPath.substringAfterLast('/')) else it
              },
              activeTabPath = if (state.activeTabPath == sourcePath) newPath else state.activeTabPath,
            )
          }
          refreshWorkspaceTree()
          showToast("Moved to ${targetFolderPath.ifBlank { "root" }}")
        }
        .onFailure { showToast("Move failed: ${it.message}") }
    }
  }

  fun importZip(uri: Uri) {
    viewModelScope.launch {
      val count = workspaceRepo.importZip(uri)
      refreshWorkspaceTree()
      showToast("Imported $count file(s) from ZIP")
    }
  }

  fun exportZip(uri: Uri) {
    viewModelScope.launch {
      val count = workspaceRepo.exportZip(uri)
      showToast("Exported $count file(s) to ZIP")
    }
  }

  fun importDeviceFolder(treeUri: Uri) {
    viewModelScope.launch {
      val count = workspaceRepo.importDeviceFolder(treeUri)
      refreshWorkspaceTree()
      showToast("Imported $count file(s) from device folder")
    }
  }

  // Search across workspace
  fun runWorkspaceSearch(
    query: String,
    isRegex: Boolean,
    caseSensitive: Boolean,
    wholeWord: Boolean,
    includeGlob: String,
    excludeGlob: String,
  ) {
    if (query.isBlank()) {
      _uiState.update { it.copy(searchResults = emptyList()) }
      return
    }
    viewModelScope.launch(Dispatchers.IO) {
      val patternStr = buildString {
        if (wholeWord) append("\\b")
        append(if (isRegex) query else Regex.escape(query))
        if (wholeWord) append("\\b")
      }
      val regex = runCatching {
        Regex(patternStr, if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))
      }.getOrNull() ?: return@launch

      val incRegex = globToRegex(includeGlob)
      val excRegex = globToRegex(excludeGlob)

      val results = mutableListOf<SearchFileResult>()
      val nodes = _uiState.value.nodes.filter { !it.isDirectory }
      val openTabs = _uiState.value.tabs.associateBy { it.path }

      for (node in nodes) {
        if (incRegex != null && !incRegex.containsMatchIn(node.path)) continue
        if (excRegex != null && excRegex.containsMatchIn(node.path)) continue
        val text = openTabs[node.path]?.content ?: workspaceRepo.readFile(node.path)
        val matchLines = mutableListOf<SearchMatchLine>()
        text.lineSequence().forEachIndexed { idx, lineText ->
          if (regex.containsMatchIn(lineText)) {
            matchLines.add(SearchMatchLine(idx + 1, lineText.trim().take(100)))
          }
        }
        if (matchLines.isNotEmpty()) {
          results.add(SearchFileResult(node.path, matchLines))
        }
      }
      _uiState.update { it.copy(searchResults = results) }
    }
  }

  private fun globToRegex(glob: String): Regex? {
    val g = glob.trim()
    if (g.isEmpty()) return null
    val escaped = Regex.escape(g).replace("\\*", ".*").replace("\\?", ".")
    return runCatching { Regex(escaped, RegexOption.IGNORE_CASE) }.getOrNull()
  }

  // Source Control (Local Snapshot + Inline Diff)
  fun toggleStagePath(path: String) {
    _uiState.update { state ->
      val next = if (path in state.stagedPaths) state.stagedPaths - path else state.stagedPaths + path
      state.copy(stagedPaths = next)
    }
  }

  fun stageAll() {
    _uiState.update { state ->
      state.copy(stagedPaths = state.scmChanges.map { it.path }.toSet())
    }
  }

  fun commitStaged(message: String) {
    val cleanMsg = message.trim()
    if (cleanMsg.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
      val staged = _uiState.value.stagedPaths
      val targetCount = if (staged.isEmpty()) _uiState.value.scmChanges.size else staged.size
      workspaceRepo.syncBaselineFromWorkspace()
      val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
      val commit = LocalCommit(
        id = UUID.randomUUID().toString().take(7),
        message = cleanMsg,
        timestamp = ts,
        fileCount = targetCount,
      )
      _uiState.update {
        it.copy(
          stagedPaths = emptySet(),
          commitHistory = listOf(commit) + it.commitHistory,
        )
      }
      refreshDiagnosticsAndScm(_uiState.value.nodes)
      appendOutput("GIT", "Committed [$cleanMsg] (${commit.id})")
      showToast("Committed ${commit.id}")
    }
  }

  // Run & Debug (HTML Preview + JS Sandbox Runner)
  fun runActiveOrProject() {
    val active = _uiState.value.activeTab
    when {
      active != null && active.language == CodeLanguage.HTML -> runHtmlPreview(active.path)
      active != null && (active.language == CodeLanguage.JAVASCRIPT || active.language == CodeLanguage.TYPESCRIPT) -> runJsSandbox(active.path, active.content)
      _uiState.value.nodes.any { it.path == "index.html" } -> runHtmlPreview("index.html")
      else -> showToast("Open an HTML or JS file to run")
    }
  }

  fun runHtmlPreview(htmlPath: String = "index.html") {
    viewModelScope.launch {
      val openTab = _uiState.value.tabs.firstOrNull { it.path == htmlPath }
      val html = openTab?.content ?: workspaceRepo.readFile(htmlPath)
      if (html.isBlank()) {
        showToast("HTML file is empty")
        return@launch
      }
      // Save open tabs to disk so linked local CSS/JS resolve cleanly via baseUrl
      _uiState.value.tabs.filter { it.isDirty }.forEach { tab ->
        workspaceRepo.writeFile(tab.path, tab.content)
      }
      appendOutput("RUN", "Launching HTML preview for $htmlPath")
      _uiState.update {
        it.copy(
          htmlPreviewVisible = true,
          htmlPreviewTitle = htmlPath,
          htmlPreviewContent = html,
          drawerOpen = false,
        )
      }
    }
  }

  fun closeHtmlPreview() {
    _uiState.update { it.copy(htmlPreviewVisible = false) }
  }

  fun runJsSandbox(filePath: String, code: String) {
    openBottomPanel(BottomPanelTab.OUTPUT)
    appendOutput("RUN", "Executing $filePath in JS sandbox...")
    viewModelScope.launch(Dispatchers.Main) {
      val webView = WebView(getApplication())
      webView.settings.javaScriptEnabled = true
      webView.webChromeClient = object : WebChromeClient() {
        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
          val level = consoleMessage.messageLevel().name
          appendOutput("JS:$level", consoleMessage.message())
          return true
        }
      }
      val wrapped = """
        (function() {
          try {
            $code
            return "Execution finished";
          } catch (err) {
            console.error(err && err.stack ? err.stack : String(err));
            return "Error: " + String(err);
          }
        })();
      """.trimIndent()
      webView.loadDataWithBaseURL("https://titancode.local/", "<html><body></body></html>", "text/html", "utf-8", null)
      delay(80)
      webView.evaluateJavascript(wrapped) { result ->
        if (!result.isNullOrBlank() && result != "null") {
          appendOutput("RESULT", result.trim('"'))
        }
        webView.destroy()
      }
    }
  }

  fun appendOutput(level: String, message: String) {
    val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    _uiState.update { state ->
      state.copy(outputLogs = (state.outputLogs + OutputLogEntry(ts, level, message)).takeLast(300))
    }
  }

  fun clearOutput() {
    _uiState.update { it.copy(outputLogs = emptyList()) }
  }

  // Terminal Sessions
  fun createTerminalSession(customSettings: TitanSettings = settings.value) {
    val id = UUID.randomUUID().toString()
    val num = terminalCounter++
    val backend = buildBackend(customSettings)
    val title = when (customSettings.terminalBackend) {
      TerminalBackendType.PTY_WEBSOCKET -> "bash #$num"
      TerminalBackendType.LOCAL_SHELL -> "sh #$num"
      TerminalBackendType.TERMUX_BRIDGE -> "termux #$num"
    }
    val session = TerminalSession(id = id, title = title, backend = backend)
    _uiState.update {
      it.copy(
        terminalSessions = it.terminalSessions + session,
        activeTerminalId = id,
      )
    }
    backend.connect(cols = 80, rows = 24)
  }

  fun selectTerminalSession(id: String) {
    _uiState.update { it.copy(activeTerminalId = id) }
  }

  fun closeTerminalSession(id: String) {
    val session = _uiState.value.terminalSessions.firstOrNull { it.id == id } ?: return
    session.backend.disconnect()
    if (session.backend is LocalShellBackend) {
      session.backend.dispose()
    }
    _uiState.update { state ->
      val remaining = state.terminalSessions.filterNot { it.id == id }
      val nextId = if (state.activeTerminalId == id) remaining.firstOrNull()?.id else state.activeTerminalId
      state.copy(terminalSessions = remaining, activeTerminalId = nextId)
    }
  }

  fun reconnectTerminalSession(id: String) {
    val currentSettings = settings.value
    val old = _uiState.value.terminalSessions.firstOrNull { it.id == id } ?: return
    old.backend.disconnect()
    if (old.backend is LocalShellBackend) old.backend.dispose()

    val newBackend = buildBackend(currentSettings)
    val updated = old.copy(backend = newBackend)
    _uiState.update { state ->
      state.copy(
        terminalSessions = state.terminalSessions.map { if (it.id == id) updated else it }
      )
    }
    newBackend.connect(cols = 80, rows = 24)
  }

  fun toggleTerminalSplit() {
    val state = _uiState.value
    if (!state.terminalSplit && state.terminalSessions.size < 2) {
      createTerminalSession()
    }
    _uiState.update { it.copy(terminalSplit = !it.terminalSplit) }
  }

  private fun buildBackend(s: TitanSettings): TerminalBackend = when (s.terminalBackend) {
    TerminalBackendType.PTY_WEBSOCKET -> PtyWebSocketBackend(s.terminalWsUrl, s.terminalToken)
    TerminalBackendType.LOCAL_SHELL -> LocalShellBackend(workspaceRepo.workspaceRoot)
    TerminalBackendType.TERMUX_BRIDGE -> TermuxBridgeBackend()
  }

  fun showToast(msg: String) {
    toastJob?.cancel()
    _uiState.update { it.copy(statusToast = msg) }
    toastJob = viewModelScope.launch {
      delay(2600)
      _uiState.update { it.copy(statusToast = null) }
    }
  }

  override fun onCleared() {
    super.onCleared()
    _uiState.value.terminalSessions.forEach { session ->
      session.backend.disconnect()
      if (session.backend is LocalShellBackend) session.backend.dispose()
    }
  }
}
