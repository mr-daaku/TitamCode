package com.example.workbench

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.editor.DiagnosticItem
import com.example.editor.DiagnosticSeverity
import com.example.editor.DiagnosticsAnalyzer
import com.example.editor.DocumentSymbol
import com.example.editor.SymbolExtractor
import com.example.editor.SyntaxHighlighter
import com.example.editor.lineToOffset
import com.example.explorer.TreeClipboardItem
import com.example.fs.CodeLanguage
import com.example.fs.ConflictResolution
import com.example.fs.EditorTab
import com.example.fs.FsNode
import com.example.fs.WorkspaceRepository
import com.example.projects.ProjectMeta
import com.example.projects.ProjectRepository
import com.example.projects.ProjectSortOrder
import com.example.projects.ProjectSummary
import com.example.projects.ProjectTemplate
import com.example.run.LanguagePackInfo
import com.example.run.LanguagePackManager
import com.example.run.LanguagePackRunner
import com.example.run.NodeRunner
import com.example.run.PackTier
import com.example.run.RunnerEvent
import com.example.settings.RunMode
import com.example.settings.SettingsRepository
import com.example.settings.TerminalBackendType
import com.example.settings.TitanSettings
import com.example.terminal.LocalShellBackend
import com.example.terminal.PtyWebSocketBackend
import com.example.terminal.TerminalBackend
import com.example.terminal.TerminalConnectionState
import com.example.terminal.TerminalSession
import com.example.terminal.TermuxBridgeBackend
import com.example.terminal.TitanShellBackend
import com.example.terminal.TitanShellHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class AppScreen {
  DESKTOP,
  WORKSPACE,
}

enum class WorkspaceMainTab(val label: String) {
  CODEBASE("Codebase"),
  TERMINAL("Terminal"),
}

enum class ActivityTab(val label: String) {
  EXPLORER("Explorer"),
  SEARCH("Search"),
  SCM("Source Control"),
  RUN("Run & Debug"),
  EXTENSIONS("Languages"),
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
  val status: String,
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
  val stack: String? = null,
  val isInternalError: Boolean = false,
)

data class WorkbenchUiState(
  val currentScreen: AppScreen = AppScreen.DESKTOP,
  val projects: List<ProjectSummary> = emptyList(),
  val activeProject: ProjectMeta? = null,
  val projectSortOrder: ProjectSortOrder = ProjectSortOrder.LAST_OPENED,
  val desktopGridLayout: Boolean = true,
  val desktopImportProgress: Pair<Float, String>? = null,
  val globalSettingsOpen: Boolean = false,
  val workspaceMainTab: WorkspaceMainTab = WorkspaceMainTab.CODEBASE,
  val nodes: List<FsNode> = emptyList(),
  val expandedDirs: Set<String> = emptySet(),
  val expandedOutlineFiles: Set<String> = emptySet(),
  val fileOutlines: Map<String, List<DocumentSymbol>> = emptyMap(),
  val treeClipboard: TreeClipboardItem? = null,
  val tabs: List<EditorTab> = emptyList(),
  val activeTabPath: String? = null,
  val activeSidebarTab: ActivityTab = ActivityTab.EXPLORER,
  val drawerOpen: Boolean = false,
  val desktopSidebarVisible: Boolean = true,
  val bottomPanelOpen: Boolean = false,
  val bottomPanelTab: BottomPanelTab = BottomPanelTab.OUTPUT,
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
  val outputAutoScroll: Boolean = true,
  val isRunningScript: Boolean = false,
  val pendingStdinPrompt: Pair<String, String>? = null,
  val lastExitCode: Int? = null,
  val searchResults: List<SearchFileResult> = emptyList(),
  val scmChanges: List<ScmFileChange> = emptyList(),
  val stagedPaths: Set<String> = emptySet(),
  val commitHistory: List<LocalCommit> = emptyList(),
  val gitBranch: String = "main",
  val terminalSessions: List<TerminalSession> = emptyList(),
  val activeTerminalId: String? = null,
  val terminalSplit: Boolean = false,
  val missingCommandHint: String? = null,
  val htmlPreviewVisible: Boolean = false,
  val htmlPreviewTitle: String = "Preview",
  val htmlPreviewContent: String = "",
  val languagePacks: List<LanguagePackInfo> = emptyList(),
  val packsStorageBytes: Long = 0L,
  val installPackPrompt: Pair<LanguagePackInfo, String>? = null,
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

  val projectRepo = ProjectRepository(application)
  val workspaceRepo = WorkspaceRepository(application)
  val languagePackManager = LanguagePackManager(application)
  private val languagePackRunner = LanguagePackRunner(application)
  private val settingsRepo = SettingsRepository(application)
  private val nodeRunner = NodeRunner(application)

  val settings: StateFlow<TitanSettings> = settingsRepo.settingsFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, TitanSettings())

  private val _uiState = MutableStateFlow(WorkbenchUiState())
  val uiState: StateFlow<WorkbenchUiState> = _uiState.asStateFlow()

  private var autoSaveJob: Job? = null
  private var toastJob: Job? = null
  private var terminalCounter = 1
  private var terminalRunnerSessionId: String? = null
  private var terminalPendingStdinId: String? = null

  init {
    viewModelScope.launch {
      projectRepo.ensureInitialized()
      refreshProjectsList()
    }
    viewModelScope.launch {
      languagePackManager.packs.collectLatest { packs ->
        _uiState.update {
          it.copy(
            languagePacks = packs,
            packsStorageBytes = languagePackManager.totalStorageBytes(),
          )
        }
      }
    }
  }

  fun updateSettings(transform: (TitanSettings) -> TitanSettings) {
    viewModelScope.launch {
      settingsRepo.update(transform)
    }
  }

  fun setGlobalSettingsOpen(open: Boolean) {
    _uiState.update { it.copy(globalSettingsOpen = open) }
  }

  // --- Desktop & Multi-Project Management ---

  fun refreshProjectsList() {
    viewModelScope.launch {
      val list = projectRepo.listSummaries(_uiState.value.projectSortOrder)
      _uiState.update { it.copy(projects = list) }
    }
  }

  fun setProjectSortOrder(order: ProjectSortOrder) {
    _uiState.update { it.copy(projectSortOrder = order) }
    refreshProjectsList()
  }

  fun toggleDesktopLayout() {
    _uiState.update { it.copy(desktopGridLayout = !it.desktopGridLayout) }
  }

  fun createBlankOrTemplateProject(
    name: String,
    template: ProjectTemplate,
    emoji: String,
    colorHex: Long,
  ) {
    viewModelScope.launch {
      runCatching {
        projectRepo.createTemplateProject(name, template, emoji, colorHex)
      }.onSuccess { meta ->
        refreshProjectsList()
        openProject(meta.id)
      }.onFailure { err ->
        showToast("Create failed: ${err.message}")
      }
    }
  }

  fun importZipAsNewProject(uri: Uri) {
    viewModelScope.launch {
      _uiState.update { it.copy(desktopImportProgress = 0.05f to "Reading ZIP archive...") }
      runCatching {
        projectRepo.importZipAsProject(uri) { pct ->
          _uiState.update { it.copy(desktopImportProgress = pct to "Importing ZIP (${(pct * 100).toInt()}%)...") }
        }
      }.onSuccess { report ->
        _uiState.update { it.copy(desktopImportProgress = null) }
        refreshProjectsList()
        openProject(report.project.id)
        showToast("Imported '${report.project.name}' (${report.importedCount} files)")
      }.onFailure { err ->
        _uiState.update { it.copy(desktopImportProgress = null) }
        showToast("ZIP import failed: ${err.message}")
      }
    }
  }

  fun cloneGitUrlAsProject(url: String, customName: String?) {
    viewModelScope.launch {
      _uiState.update { it.copy(desktopImportProgress = 0.1f to "Cloning repository...") }
      runCatching {
        projectRepo.cloneGitUrlAsProject(url, customName) { pct, msg ->
          _uiState.update { it.copy(desktopImportProgress = pct to msg) }
        }
      }.onSuccess { meta ->
        _uiState.update { it.copy(desktopImportProgress = null) }
        refreshProjectsList()
        openProject(meta.id)
        showToast("Cloned '${meta.name}'")
      }.onFailure { err ->
        _uiState.update { it.copy(desktopImportProgress = null) }
        showToast("Clone failed: ${err.message}")
      }
    }
  }

  fun renameProject(projectId: String, newName: String) {
    viewModelScope.launch {
      runCatching { projectRepo.renameProject(projectId, newName) }
        .onSuccess { updated ->
          _uiState.update { st ->
            st.copy(activeProject = if (st.activeProject?.id == projectId) updated else st.activeProject)
          }
          refreshProjectsList()
          showToast("Renamed to ${updated.name}")
        }
        .onFailure { err -> showToast("Rename failed: ${err.message}") }
    }
  }

  fun duplicateProject(projectId: String) {
    viewModelScope.launch {
      runCatching { projectRepo.duplicateProject(projectId) }
        .onSuccess { copy ->
          refreshProjectsList()
          showToast("Duplicated as ${copy.name}")
        }
        .onFailure { showToast("Duplicate failed: ${it.message}") }
    }
  }

  fun exportProjectZip(projectId: String, uri: Uri) {
    viewModelScope.launch {
      runCatching { projectRepo.exportProjectZip(projectId, uri) }
        .onSuccess { count -> showToast("Exported $count file(s) to ZIP") }
        .onFailure { showToast("Export failed: ${it.message}") }
    }
  }

  fun updateProjectIconColor(projectId: String, emoji: String, colorHex: Long) {
    viewModelScope.launch {
      val updated = projectRepo.updateProjectMeta(projectId) {
        it.copy(iconEmoji = emoji, colorHex = colorHex)
      }
      if (updated != null && _uiState.value.activeProject?.id == projectId) {
        _uiState.update { it.copy(activeProject = updated) }
      }
      refreshProjectsList()
    }
  }

  fun deleteProject(projectId: String) {
    viewModelScope.launch {
      projectRepo.deleteProject(projectId)
      if (_uiState.value.activeProject?.id == projectId) {
        returnToDesktop()
      } else {
        refreshProjectsList()
      }
      showToast("Project deleted")
    }
  }

  fun updateProjectEnvVars(newEnvVars: Map<String, String>) {
    val activeId = _uiState.value.activeProject?.id ?: return
    viewModelScope.launch {
      val updated = projectRepo.updateProjectMeta(activeId) { it.copy(envVars = newEnvVars) }
      if (updated != null) {
        _uiState.update { it.copy(activeProject = updated) }
      }
    }
  }

  fun openProject(projectId: String) {
    viewModelScope.launch {
      val meta = projectRepo.markOpened(projectId) ?: projectRepo.getProjectMeta(projectId) ?: return@launch
      workspaceRepo.bindProjectRoot(projectRepo.projectDir(meta.id), projectRepo.baselineDir(meta.id))
      workspaceRepo.ensureWorkspaceDirsOnly()
      disposeAllTerminals()

      val currentSettings = settings.value
      _uiState.update {
        it.copy(
          currentScreen = AppScreen.WORKSPACE,
          activeProject = meta,
          workspaceMainTab = WorkspaceMainTab.CODEBASE,
          tabs = emptyList(),
          activeTabPath = null,
          nodes = emptyList(),
          expandedDirs = meta.expandedDirs,
          expandedOutlineFiles = emptySet(),
          fileOutlines = emptyMap(),
          treeClipboard = null,
          drawerOpen = false,
          bottomPanelOpen = false,
          findVisible = false,
          commandPaletteOpen = false,
          goToLineOpen = false,
          htmlPreviewVisible = false,
          diagnostics = emptyList(),
          scmChanges = emptyList(),
          stagedPaths = emptySet(),
          commitHistory = emptyList(),
          gitBranch = meta.gitBranch,
          terminalSessions = emptyList(),
          activeTerminalId = null,
          outputLogs = emptyList(),
          lastExitCode = null,
        )
      }

      val nodes = workspaceRepo.listAllNodes()
      _uiState.update { it.copy(nodes = nodes) }
      refreshDiagnosticsScmAndOutlines(nodes)

      // Open an existing starter file ONLY if the project already has files (Blank projects stay 0 files)
      val starterCandidates = listOf("index.mjs", "src/app.js", "index.html", "main.py", "README.md")
      val firstFile = starterCandidates.firstOrNull { cand -> nodes.any { !it.isDirectory && it.path == cand } }
        ?: nodes.firstOrNull { !it.isDirectory }?.path
      if (firstFile != null) {
        openFile(firstFile, closeDrawer = false)
      }

      createTerminalSession(currentSettings)
      appendOutput("INFO", "Opened '${meta.name}' (${nodes.count { !it.isDirectory }} file(s))")
    }
  }

  fun returnToDesktop() {
    viewModelScope.launch {
      _uiState.value.tabs.filter { it.isDirty }.forEach { tab ->
        workspaceRepo.writeFile(tab.path, tab.content)
      }
      _uiState.update {
        it.copy(
          currentScreen = AppScreen.DESKTOP,
          drawerOpen = false,
          bottomPanelOpen = false,
          commandPaletteOpen = false,
          goToLineOpen = false,
          htmlPreviewVisible = false,
        )
      }
      refreshProjectsList()
    }
  }

  fun setWorkspaceMainTab(tab: WorkspaceMainTab) {
    _uiState.update { it.copy(workspaceMainTab = tab) }
  }

  // --- Workspace Explorer & Tree State ---

  fun refreshWorkspaceTree() {
    viewModelScope.launch {
      val statusMap = _uiState.value.scmChanges.associate { it.path to it.status }
      val nodes = workspaceRepo.listAllNodes(statusMap)
      _uiState.update { it.copy(nodes = nodes) }
      refreshDiagnosticsScmAndOutlines(nodes)
    }
  }

  private fun refreshDiagnosticsScmAndOutlines(nodes: List<FsNode>) {
    viewModelScope.launch(Dispatchers.IO) {
      val allDiagnostics = mutableListOf<DiagnosticItem>()
      val changes = mutableListOf<ScmFileChange>()
      val outlines = mutableMapOf<String, List<DocumentSymbol>>()
      val openTabsByPath = _uiState.value.tabs.associateBy { it.path }

      for (node in nodes.filter { !it.isDirectory }.take(80)) {
        val currentText = openTabsByPath[node.path]?.content ?: workspaceRepo.readFile(node.path)
        allDiagnostics.addAll(DiagnosticsAnalyzer.analyze(node.path, currentText, node.language))
        val syms = SymbolExtractor.extract(
          currentText,
          if (node.fileMeta.isEnvFile) CodeLanguage.DOTENV else node.language,
        )
        if (syms.isNotEmpty()) {
          outlines[node.path] = syms
        }
        val baseline = workspaceRepo.readBaselineFile(node.path)
        if (baseline == null) {
          changes.add(ScmFileChange(node.path, "A", "", currentText))
        } else if (baseline != currentText) {
          changes.add(ScmFileChange(node.path, "M", baseline, currentText))
        }
      }

      val statusByPath = changes.associate { it.path to it.status }
      val annotatedNodes = nodes.map { node ->
        if (!node.isDirectory) node.copy(gitStatus = statusByPath[node.path]) else node
      }

      _uiState.update {
        it.copy(
          nodes = annotatedNodes,
          diagnostics = allDiagnostics,
          scmChanges = changes,
          fileOutlines = outlines,
        )
      }
    }
  }

  fun toggleDirExpanded(path: String) {
    val cur = _uiState.value.expandedDirs
    val next = if (path in cur) cur - path else cur + path
    updateExpandedDirs(next)
  }

  fun expandAllDirs() {
    val allDirs = _uiState.value.nodes.filter { it.isDirectory }.map { it.path }.toSet()
    updateExpandedDirs(allDirs)
  }

  fun collapseAllDirs() {
    updateExpandedDirs(emptySet())
  }

  fun expandSubtreeDirs(dirPath: String, expand: Boolean) {
    val cur = _uiState.value.expandedDirs
    val subDirs = _uiState.value.nodes
      .filter { it.isDirectory && (it.path == dirPath || it.path.startsWith("$dirPath/")) }
      .map { it.path }
      .toSet()
    val next = if (expand) cur + subDirs else cur - subDirs
    updateExpandedDirs(next)
  }

  private fun updateExpandedDirs(next: Set<String>) {
    _uiState.update { it.copy(expandedDirs = next) }
    val projId = _uiState.value.activeProject?.id ?: return
    viewModelScope.launch {
      projectRepo.updateProjectMeta(projId) { it.copy(expandedDirs = next) }
    }
  }

  fun toggleFileOutline(path: String) {
    _uiState.update { st ->
      val cur = st.expandedOutlineFiles
      st.copy(expandedOutlineFiles = if (path in cur) cur - path else cur + path)
    }
  }

  fun copyOrCutNode(path: String, isCut: Boolean) {
    _uiState.update { it.copy(treeClipboard = TreeClipboardItem(path, isCut)) }
    showToast("${if (isCut) "Cut" else "Copied"} ${path.substringAfterLast('/')}")
  }

  fun pasteIntoFolder(targetFolder: String, resolution: ConflictResolution) {
    val clip = _uiState.value.treeClipboard ?: return
    viewModelScope.launch {
      runCatching {
        if (clip.isCut) {
          val newPath = workspaceRepo.move(clip.path, targetFolder, resolution)
          _uiState.update { it.copy(treeClipboard = null) }
          newPath
        } else {
          workspaceRepo.copyIntoFolder(clip.path, targetFolder, resolution)?.path
        }
      }.onSuccess { resultPath ->
        if (targetFolder.isNotBlank()) {
          updateExpandedDirs(_uiState.value.expandedDirs + targetFolder)
        }
        refreshWorkspaceTree()
        if (resultPath != null) showToast("Pasted ${resultPath.substringAfterLast('/')}")
      }.onFailure { showToast("Paste failed: ${it.message}") }
    }
  }

  // --- Editor & Tabs ---

  fun openFile(path: String, targetLine: Int? = null, closeDrawer: Boolean = true) {
    viewModelScope.launch {
      val cleanPath = path.trimStart('/')
      val existing = _uiState.value.tabs.firstOrNull { it.path == cleanPath }
      if (existing != null) {
        val offset = targetLine?.let { lineToOffset(existing.content, it) } ?: existing.cursorIndex
        _uiState.update { state ->
          state.copy(
            workspaceMainTab = WorkspaceMainTab.CODEBASE,
            activeTabPath = cleanPath,
            drawerOpen = if (closeDrawer) false else state.drawerOpen,
            tabs = state.tabs.map {
              if (it.path == cleanPath && targetLine != null) it.copy(cursorIndex = offset, selectionEnd = offset) else it
            },
            scrollToLineRequest = targetLine?.let { it to System.nanoTime() },
          )
        }
        return@launch
      }

      val content = workspaceRepo.readFile(cleanPath)
      val name = cleanPath.substringAfterLast('/')
      val offset = targetLine?.let { lineToOffset(content, it) } ?: 0
      val newTab = EditorTab(
        path = cleanPath,
        name = name,
        content = content,
        savedContent = content,
        cursorIndex = offset,
        selectionEnd = offset,
      )
      _uiState.update { state ->
        state.copy(
          workspaceMainTab = WorkspaceMainTab.CODEBASE,
          tabs = state.tabs + newTab,
          activeTabPath = cleanPath,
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
      state.copy(tabs = state.tabs.filter { it.path == keepPath }, activeTabPath = keepPath)
    }
  }

  fun closeSavedTabs() {
    _uiState.update { state ->
      val remaining = state.tabs.filter { it.isDirty }
      val nextActive = if (remaining.any { it.path == state.activeTabPath }) state.activeTabPath else remaining.firstOrNull()?.path
      state.copy(tabs = remaining, activeTabPath = nextActive)
    }
  }

  fun toggleMaskEnv(path: String) {
    _uiState.update { state ->
      state.copy(
        tabs = state.tabs.map { tab ->
          if (tab.path == path) tab.copy(maskEnvValues = !tab.maskEnvValues) else tab
        }
      )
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
      refreshDiagnosticsScmAndOutlines(_uiState.value.nodes)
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
      refreshDiagnosticsScmAndOutlines(_uiState.value.nodes)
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
    if (tab == BottomPanelTab.TERMINAL) {
      _uiState.update { it.copy(workspaceMainTab = WorkspaceMainTab.TERMINAL) }
    } else {
      _uiState.update {
        it.copy(
          workspaceMainTab = WorkspaceMainTab.CODEBASE,
          bottomPanelOpen = true,
          bottomPanelTab = tab,
          bottomPanelFraction = fraction ?: it.bottomPanelFraction,
        )
      }
    }
  }

  fun toggleBottomPanel(preferredTab: BottomPanelTab = BottomPanelTab.OUTPUT) {
    _uiState.update {
      if (it.bottomPanelOpen) it.copy(bottomPanelOpen = false)
      else it.copy(workspaceMainTab = WorkspaceMainTab.CODEBASE, bottomPanelOpen = true, bottomPanelTab = preferredTab)
    }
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
    _uiState.update { it.copy(activeMatchIndex = nextIdx, scrollToLineRequest = line to System.nanoTime()) }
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
          if (parentPath.isNotBlank()) updateExpandedDirs(_uiState.value.expandedDirs + parentPath)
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
        .onSuccess { node ->
          val nextExp = _uiState.value.expandedDirs + node.path + (if (parentPath.isNotBlank()) setOf(parentPath) else emptySet())
          updateExpandedDirs(nextExp)
          refreshWorkspaceTree()
          showToast("Created folder ${node.name}")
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

  fun moveNode(sourcePath: String, targetFolderPath: String, resolution: ConflictResolution) {
    viewModelScope.launch {
      runCatching { workspaceRepo.move(sourcePath, targetFolderPath, resolution) }
        .onSuccess { newPath ->
          _uiState.update { state ->
            state.copy(
              tabs = state.tabs.map {
                if (it.path == sourcePath) it.copy(path = newPath, name = newPath.substringAfterLast('/')) else it
              },
              activeTabPath = if (state.activeTabPath == sourcePath) newPath else state.activeTabPath,
            )
          }
          if (targetFolderPath.isNotBlank()) updateExpandedDirs(_uiState.value.expandedDirs + targetFolderPath)
          refreshWorkspaceTree()
          showToast("Moved to ${targetFolderPath.ifBlank { "root" }}")
        }
        .onFailure { showToast("Move failed: ${it.message}") }
    }
  }

  fun importZip(uri: Uri) {
    viewModelScope.launch {
      runCatching { workspaceRepo.importZipIntoCurrentWorkspace(uri) }
        .onSuccess { count ->
          refreshWorkspaceTree()
          showToast("Imported $count file(s) from ZIP")
        }
        .onFailure { showToast("ZIP import failed: ${it.message}") }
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
    _uiState.update { state -> state.copy(stagedPaths = state.scmChanges.map { it.path }.toSet()) }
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
      refreshDiagnosticsScmAndOutlines(_uiState.value.nodes)
      appendOutput("GIT", "Committed [$cleanMsg] (${commit.id})")
      showToast("Committed ${commit.id}")
    }
  }

  // Language Packs
  fun installLanguagePack(packId: String, autoRunFileAfter: String? = null) {
    viewModelScope.launch {
      _uiState.update { it.copy(installPackPrompt = null) }
      val res = languagePackManager.installPack(packId, settings.value.downloadPacksWifiOnly)
      res.onSuccess { pack ->
        showToast("Installed ${pack.name}")
        if (autoRunFileAfter != null) {
          val content = _uiState.value.tabs.firstOrNull { it.path == autoRunFileAfter }?.content
            ?: workspaceRepo.readFile(autoRunFileAfter)
          val lang = com.example.fs.FileTypeCatalog.resolveFile(autoRunFileAfter).language
          runPackFileInApp(pack.id, autoRunFileAfter, content, lang)
        }
      }.onFailure { err ->
        showToast(err.message ?: "Pack install failed")
      }
    }
  }

  fun removeLanguagePack(packId: String) {
    viewModelScope.launch {
      languagePackManager.removePack(packId)
      showToast("Removed $packId pack")
    }
  }

  fun dismissInstallPackPrompt() {
    _uiState.update { it.copy(installPackPrompt = null) }
  }

  // Run & Debug
  fun runActiveOrProject() {
    val active = _uiState.value.activeTab
    val currentSettings = settings.value
    when {
      active != null && active.language == CodeLanguage.HTML -> runHtmlPreview(active.path)
      active != null && (active.language == CodeLanguage.JAVASCRIPT || active.language == CodeLanguage.REACT_JSX) -> {
        dispatchJsRun(active.path, active.content, stripTs = false, currentSettings)
      }
      active != null && (active.language == CodeLanguage.TYPESCRIPT || active.language == CodeLanguage.REACT_TSX) -> {
        dispatchJsRun(active.path, active.content, stripTs = true, currentSettings)
      }
      active != null && active.language in setOf(
        CodeLanguage.PYTHON, CodeLanguage.SQL, CodeLanguage.LUA, CodeLanguage.RUBY, CodeLanguage.PHP
      ) -> {
        val pack = languagePackManager.packForLanguage(active.language)
        if (pack == null) {
          showToast("No offline runner available for ${active.language.displayName}")
        } else if (!pack.installed) {
          _uiState.update { it.copy(installPackPrompt = pack to active.path) }
        } else {
          runPackFileInApp(pack.id, active.path, active.content, active.language)
        }
      }
      active != null && active.language in setOf(CodeLanguage.CPP, CodeLanguage.JAVA, CodeLanguage.GO, CodeLanguage.RUST) -> {
        openBottomPanel(BottomPanelTab.OUTPUT)
        appendOutput("WARN", "${active.language.displayName} requires a Remote PTY server. Configure wss:// in Settings → Terminal.")
        showToast("Needs Remote PTY server")
      }
      _uiState.value.nodes.any { it.path == "index.html" } -> runHtmlPreview("index.html")
      else -> showToast("Open a runnable file (JS/MJS/TS/HTML/Python/SQL) to run")
    }
  }

  private fun dispatchJsRun(filePath: String, code: String, stripTs: Boolean, currentSettings: TitanSettings) {
    val connectedPty = _uiState.value.terminalSessions.firstOrNull {
      it.backend is PtyWebSocketBackend && it.backend.status.value == TerminalConnectionState.CONNECTED
    }
    val shouldUseTerminal = when (currentSettings.runMode) {
      RunMode.TERMINAL -> true
      RunMode.IN_APP -> false
      RunMode.AUTO -> connectedPty != null
    }
    if (shouldUseTerminal && connectedPty != null) {
      viewModelScope.launch {
        workspaceRepo.writeFile(filePath, code)
        _uiState.update { it.copy(workspaceMainTab = WorkspaceMainTab.TERMINAL) }
        selectTerminalSession(connectedPty.id)
        val cmd = if (stripTs) "npx ts-node $filePath\r" else "node $filePath\r"
        connectedPty.backend.write(cmd)
      }
    } else {
      runJsSandbox(filePath, code, stripTypeScript = stripTs)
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

  private fun mergedEnvVars(): Map<String, String> =
    settings.value.envVars + (_uiState.value.activeProject?.envVars ?: emptyMap())

  fun runPackFileInApp(
    packId: String,
    filePath: String,
    code: String,
    language: CodeLanguage,
    targetTerminalSessionId: String? = null,
  ) {
    val bundle = languagePackManager.readInstalledBundle(packId)
    if (bundle.isNullOrBlank()) {
      val pack = languagePackManager.packs.value.firstOrNull { it.id == packId }
      if (pack != null) {
        _uiState.update { it.copy(installPackPrompt = pack to filePath) }
      }
      return
    }
    if (targetTerminalSessionId == null) {
      openBottomPanel(BottomPanelTab.OUTPUT)
      appendOutput("RUN", "Running $filePath with ${language.displayName} pack...")
    }
    _uiState.update { it.copy(isRunningScript = true, lastExitCode = null, drawerOpen = false) }
    languagePackRunner.runWithPack(
      filePath = filePath,
      code = code,
      language = language,
      packBundleJs = bundle,
      timeoutSec = settings.value.runnerTimeoutSec,
      onEvent = { ev -> handleRunnerEvent(ev, targetTerminalSessionId) },
    )
  }

  fun runJsSandbox(
    filePath: String,
    code: String,
    argv: List<String> = emptyList(),
    stripTypeScript: Boolean = false,
    targetTerminalSessionId: String? = null,
  ) {
    viewModelScope.launch(Dispatchers.IO) {
      val openTabs = _uiState.value.tabs.associateBy { it.path }
      val vfsMap = mutableMapOf<String, String>()
      for (node in _uiState.value.nodes.filter { !it.isDirectory }.take(120)) {
        if (node.sizeBytes <= 512 * 1024L) {
          vfsMap[node.path] = openTabs[node.path]?.content ?: workspaceRepo.readFile(node.path)
        }
      }
      vfsMap[filePath] = code

      terminalRunnerSessionId = targetTerminalSessionId
      terminalPendingStdinId = null

      if (targetTerminalSessionId == null) {
        openBottomPanel(BottomPanelTab.OUTPUT)
        appendOutput("RUN", "Running $filePath with TitanCode Node runner...")
      }
      _uiState.update {
        it.copy(
          isRunningScript = true,
          pendingStdinPrompt = null,
          lastExitCode = null,
          drawerOpen = false,
        )
      }

      nodeRunner.start(
        entryFile = filePath,
        code = code,
        virtualFiles = vfsMap,
        envVars = mergedEnvVars(),
        argv = argv,
        timeoutSec = settings.value.runnerTimeoutSec,
        stripTypeScript = stripTypeScript,
        onEvent = { ev -> handleRunnerEvent(ev, targetTerminalSessionId) },
      )
    }
  }

  private fun handleRunnerEvent(ev: RunnerEvent, terminalSessionId: String?) {
    val termSession = terminalSessionId?.let { id -> _uiState.value.terminalSessions.firstOrNull { it.id == id } }
    val titanShell = termSession?.backend as? TitanShellBackend
    val localBackend = termSession?.backend as? LocalShellBackend

    fun emitTerminalLine(line: String) {
      when {
        titanShell != null -> {
          // Emit directly to active TitanShell session output
          viewModelScope.launch {
            // TitanShell's shared outputFlow isn't public to push outside write(), so fallback to output panel if needed
            appendOutput("RUN", line.replace(Regex("\u001b\\[[0-9;]*m"), ""))
          }
        }
        localBackend != null -> localBackend.emitExternalOutput(line)
      }
    }

    when (ev) {
      is RunnerEvent.Log -> {
        if (localBackend != null) {
          val color = when (ev.level) {
            "ERROR" -> "\u001b[31m"
            "WARN" -> "\u001b[33m"
            else -> ""
          }
          val reset = if (color.isNotEmpty()) "\u001b[0m" else ""
          emitTerminalLine("$color${ev.message}$reset\r\n")
          if (!ev.stack.isNullOrBlank()) {
            emitTerminalLine("\u001b[90m${ev.stack}\u001b[0m\r\n")
          }
        } else {
          appendOutput(ev.level, ev.message, ev.stack, ev.isInternalError)
        }
      }
      is RunnerEvent.WaitingForStdin -> {
        if (localBackend != null) {
          terminalPendingStdinId = ev.requestId
          if (ev.prompt.isNotBlank()) localBackend.emitExternalOutput(ev.prompt)
        } else {
          if (ev.prompt.isNotBlank()) appendOutput("STDIN", ev.prompt)
          _uiState.update { it.copy(pendingStdinPrompt = ev.requestId to ev.prompt) }
        }
      }
      is RunnerEvent.StdinCleared -> _uiState.update { it.copy(pendingStdinPrompt = null) }
      is RunnerEvent.FsWrite -> {
        viewModelScope.launch {
          workspaceRepo.writeFile(ev.path, ev.content)
          refreshWorkspaceTree()
        }
      }
      is RunnerEvent.FsMkdir -> {
        viewModelScope.launch {
          runCatching { workspaceRepo.createFolder("", ev.path, overwrite = true) }
          refreshWorkspaceTree()
        }
      }
      is RunnerEvent.FsDelete -> {
        viewModelScope.launch {
          workspaceRepo.delete(ev.path)
          refreshWorkspaceTree()
        }
      }
      is RunnerEvent.Finished -> {
        terminalRunnerSessionId = null
        terminalPendingStdinId = null
        if (localBackend != null) {
          localBackend.emitExternalOutput("\u001b[90m[exited with code ${ev.exitCode}]\u001b[0m\r\n")
          localBackend.emitPrompt()
        } else {
          appendOutput("EXIT", "Process exited with code ${ev.exitCode}")
        }
        _uiState.update {
          it.copy(
            isRunningScript = false,
            pendingStdinPrompt = null,
            lastExitCode = ev.exitCode,
          )
        }
      }
    }
  }

  fun submitRunnerStdin(line: String) {
    val prompt = _uiState.value.pendingStdinPrompt ?: return
    appendOutput("INPUT", "> $line")
    _uiState.update { it.copy(pendingStdinPrompt = null) }
    nodeRunner.provideStdin(prompt.first, line)
  }

  fun stopRunningScript() {
    val termId = terminalRunnerSessionId
    languagePackRunner.stop()
    nodeRunner.stop(emitStopped = true) { ev -> handleRunnerEvent(ev, termId) }
  }

  fun toggleOutputAutoScroll() {
    _uiState.update { it.copy(outputAutoScroll = !it.outputAutoScroll) }
  }

  fun appendOutput(
    level: String,
    message: String,
    stack: String? = null,
    isInternalError: Boolean = false,
  ) {
    val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    _uiState.update { state ->
      state.copy(
        outputLogs = (state.outputLogs + OutputLogEntry(ts, level, message, stack, isInternalError)).takeLast(400)
      )
    }
  }

  fun clearOutput() {
    _uiState.update { it.copy(outputLogs = emptyList()) }
  }

  // --- Terminal Sessions ---

  fun createTerminalSession(customSettings: TitanSettings = settings.value) {
    val id = UUID.randomUUID().toString()
    val num = terminalCounter++
    val backend = buildBackend(id, customSettings)
    val title = when (customSettings.terminalBackend) {
      TerminalBackendType.TITANSHELL -> "${customSettings.shellProfile.shortLabel.lowercase()} #$num"
      TerminalBackendType.PTY_WEBSOCKET -> "pty #$num"
      TerminalBackendType.LOCAL_SHELL -> "sh #$num"
      TerminalBackendType.TERMUX_BRIDGE -> "termux #$num"
    }
    val session = TerminalSession(id = id, title = title, backend = backend)
    _uiState.update {
      it.copy(terminalSessions = it.terminalSessions + session, activeTerminalId = id)
    }
    if (backend is LocalShellBackend) {
      viewModelScope.launch {
        backend.missingCommandFlow.collect { cmd ->
          _uiState.update { it.copy(missingCommandHint = cmd) }
        }
      }
    }
    backend.connect(cols = 80, rows = 24)
  }

  fun dismissMissingCommandHint() {
    _uiState.update { it.copy(missingCommandHint = null) }
  }

  fun selectTerminalSession(id: String) {
    _uiState.update { it.copy(activeTerminalId = id) }
  }

  fun closeTerminalSession(id: String) {
    val session = _uiState.value.terminalSessions.firstOrNull { it.id == id } ?: return
    disposeBackend(session.backend)
    _uiState.update { state ->
      val remaining = state.terminalSessions.filterNot { it.id == id }
      val nextId = if (state.activeTerminalId == id) remaining.firstOrNull()?.id else state.activeTerminalId
      state.copy(terminalSessions = remaining, activeTerminalId = nextId)
    }
  }

  fun reconnectTerminalSession(id: String) {
    val currentSettings = settings.value
    val old = _uiState.value.terminalSessions.firstOrNull { it.id == id } ?: return
    disposeBackend(old.backend)

    val newBackend = buildBackend(id, currentSettings)
    val prefix = when (currentSettings.terminalBackend) {
      TerminalBackendType.TITANSHELL -> currentSettings.shellProfile.shortLabel.lowercase()
      TerminalBackendType.PTY_WEBSOCKET -> "pty"
      TerminalBackendType.LOCAL_SHELL -> "sh"
      TerminalBackendType.TERMUX_BRIDGE -> "termux"
    }
    val updated = old.copy(title = old.title.replaceBefore(" ", prefix), backend = newBackend)
    _uiState.update { state ->
      state.copy(
        missingCommandHint = null,
        terminalSessions = state.terminalSessions.map { if (it.id == id) updated else it },
      )
    }
    if (newBackend is LocalShellBackend) {
      viewModelScope.launch {
        newBackend.missingCommandFlow.collect { cmd ->
          _uiState.update { it.copy(missingCommandHint = cmd) }
        }
      }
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

  private fun buildBackend(sessionId: String, s: TitanSettings): TerminalBackend = when (s.terminalBackend) {
    TerminalBackendType.TITANSHELL -> TitanShellBackend(
      initialProfile = s.shellProfile,
      host = object : TitanShellHost {
        override fun projectName(): String = _uiState.value.activeProject?.name ?: "workspace"
        override fun projectRoot(): File = workspaceRepo.workspaceRoot
        override fun envVars(): Map<String, String> = mergedEnvVars()
        override fun gitBranch(): String = _uiState.value.gitBranch
        override fun changedFiles(): List<Pair<String, String>> =
          _uiState.value.scmChanges.map { it.path to it.status }

        override fun gitCommit(message: String): String {
          workspaceRepo.syncBaselineFromWorkspace()
          val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
          val commit = LocalCommit(
            id = UUID.randomUUID().toString().take(7),
            message = message,
            timestamp = ts,
            fileCount = _uiState.value.scmChanges.size,
          )
          _uiState.update { it.copy(commitHistory = listOf(commit) + it.commitHistory, stagedPaths = emptySet()) }
          refreshWorkspaceTree()
          return "[${_uiState.value.gitBranch} ${commit.id}] $message"
        }

        override fun gitLog(): List<String> =
          _uiState.value.commitHistory.map { "${it.id} (${it.timestamp}) ${it.message}" }

        override fun gitDiff(filePath: String?): String {
          val targets = _uiState.value.scmChanges.filter { filePath == null || it.path == filePath }
          if (targets.isEmpty()) return "No changes."
          return targets.joinToString("\r\n") { ch ->
            "--- a/${ch.path}\r\n+++ b/${ch.path}\r\n[Modified: ${ch.newContent.length} chars vs ${ch.oldContent.length} baseline]"
          }
        }

        override fun gitCheckoutBranch(branch: String, create: Boolean): String {
          _uiState.update { it.copy(gitBranch = branch) }
          _uiState.value.activeProject?.id?.let { id ->
            viewModelScope.launch { projectRepo.updateProjectMeta(id) { it.copy(gitBranch = branch) } }
          }
          return if (create) "Switched to a new branch '$branch'" else "Switched to branch '$branch'"
        }

        override fun runNodeFile(relPath: String, args: List<String>, stripTs: Boolean) {
          viewModelScope.launch {
            val code = _uiState.value.tabs.firstOrNull { it.path == relPath }?.content
              ?: workspaceRepo.readFile(relPath)
            runJsSandbox(relPath, code, argv = args, stripTypeScript = stripTs)
          }
        }

        override fun runPackFile(packId: String, relPath: String) {
          viewModelScope.launch {
            val pack = languagePackManager.packs.value.firstOrNull { it.id == packId }
            if (pack != null && !pack.installed) {
              _uiState.update { it.copy(installPackPrompt = pack to relPath) }
            } else {
              val code = _uiState.value.tabs.firstOrNull { it.path == relPath }?.content
                ?: workspaceRepo.readFile(relPath)
              val lang = com.example.fs.FileTypeCatalog.resolveFile(relPath).language
              runPackFileInApp(packId, relPath, code, lang)
            }
          }
        }

        override fun listLanguagePacks(): List<String> =
          languagePackManager.packs.value.map { p ->
            val st = if (p.installed) "INSTALLED" else p.estimatedSizeLabel
            "${p.id.padEnd(12)} ${p.name.padEnd(22)} [$st]"
          }

        override suspend fun installLanguagePack(packId: String): Result<String> {
          return languagePackManager.installPack(packId, settings.value.downloadPacksWifiOnly)
            .map { "Installed ${it.name} v${it.version}" }
        }

        override suspend fun removeLanguagePack(packId: String): String {
          languagePackManager.removePack(packId)
          return "Removed $packId pack."
        }

        override suspend fun cloneGitRepo(url: String): String {
          val meta = projectRepo.cloneGitUrlAsProject(url)
          refreshProjectsList()
          return "Cloned '${meta.name}' into Desktop Projects."
        }

        override fun refreshTree() {
          refreshWorkspaceTree()
        }
      },
      onInterceptStdin = { typedLine ->
        val reqId = terminalPendingStdinId
        if (reqId != null && terminalRunnerSessionId == sessionId) {
          terminalPendingStdinId = null
          nodeRunner.provideStdin(reqId, typedLine)
          true
        } else false
      },
    )
    TerminalBackendType.PTY_WEBSOCKET -> PtyWebSocketBackend(s.terminalWsUrl, s.terminalToken)
    TerminalBackendType.LOCAL_SHELL -> LocalShellBackend(
      workspaceDir = workspaceRepo.workspaceRoot,
      onInterceptNode = { req ->
        viewModelScope.launch {
          val openTab = _uiState.value.tabs.firstOrNull { it.path == req.filePath }
          val code = openTab?.content ?: workspaceRepo.readFile(req.filePath)
          if (code.isBlank()) {
            val session = _uiState.value.terminalSessions.firstOrNull { it.id == sessionId }
            val local = session?.backend as? LocalShellBackend
            local?.emitExternalOutput("\u001b[31mError: Cannot find module '${req.filePath}'\u001b[0m\r\n")
            local?.emitPrompt()
          } else {
            runJsSandbox(req.filePath, code, argv = req.args, targetTerminalSessionId = sessionId)
          }
        }
      },
      onInterceptStdin = { typedLine ->
        val reqId = terminalPendingStdinId
        if (reqId != null && terminalRunnerSessionId == sessionId) {
          terminalPendingStdinId = null
          nodeRunner.provideStdin(reqId, typedLine)
          true
        } else false
      },
    )
    TerminalBackendType.TERMUX_BRIDGE -> TermuxBridgeBackend()
  }

  private fun disposeBackend(backend: TerminalBackend) {
    backend.disconnect()
    when (backend) {
      is TitanShellBackend -> backend.dispose()
      is LocalShellBackend -> backend.dispose()
      is PtyWebSocketBackend -> backend.dispose()
    }
  }

  private fun disposeAllTerminals() {
    _uiState.value.terminalSessions.forEach { disposeBackend(it.backend) }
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
    languagePackRunner.stop()
    nodeRunner.stop(emitStopped = false)
    disposeAllTerminals()
  }
}
