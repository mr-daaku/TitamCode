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
import com.example.editor.offsetToLineCol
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
import com.example.runtime.DoctorReport
import com.example.runtime.GuestShellProfile
import com.example.runtime.ManagedPtySession
import com.example.runtime.PtyOutputChunk
import com.example.runtime.RuntimeDoctor
import com.example.runtime.RuntimeInstaller
import com.example.runtime.RuntimeState
import com.example.runtime.SessionManager
import com.example.runtime.TerminalService
import com.example.settings.SettingsRepository
import com.example.settings.TitanSettings
import com.example.storage.SafStorageHelper
import com.example.terminal.PreviewType
import com.example.terminal.RunCommandMapper
import com.example.terminal.TerminalThemeId
import com.example.terminal.TerminalThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
  PROBLEMS("PROBLEMS"),
  LOGS("LOGS"),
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

data class WorkbenchLogEntry(
  val timestamp: String,
  val level: String,
  val message: String,
)

data class WorkbenchUiState(
  val currentScreen: AppScreen = AppScreen.DESKTOP,
  val projects: List<ProjectSummary> = emptyList(),
  val activeProject: ProjectMeta? = null,
  val projectSortOrder: ProjectSortOrder = ProjectSortOrder.LAST_OPENED,
  val desktopGridLayout: Boolean = true,
  val desktopImportProgress: Pair<Float, String>? = null,
  val undoDeletedProject: ProjectMeta? = null,
  val globalSettingsOpen: Boolean = false,
  val doctorOpen: Boolean = false,
  val doctorReport: DoctorReport? = null,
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
  val bottomPanelTab: BottomPanelTab = BottomPanelTab.PROBLEMS,
  val bottomPanelFraction: Float = 0.36f,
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
  val logs: List<WorkbenchLogEntry> = emptyList(),
  val searchResults: List<SearchFileResult> = emptyList(),
  val scmChanges: List<ScmFileChange> = emptyList(),
  val stagedPaths: Set<String> = emptySet(),
  val commitHistory: List<LocalCommit> = emptyList(),
  val gitBranch: String = "main",
  val terminalSessions: List<ManagedPtySession> = emptyList(),
  val activeTerminalId: String? = null,
  val htmlPreviewVisible: Boolean = false,
  val htmlPreviewTitle: String = "Preview",
  val htmlPreviewContent: String = "",
  val languagePacks: List<LanguagePackInfo> = emptyList(),
  val estimatedInstalledMb: Int = 0,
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
  val runtimeInstaller = RuntimeInstaller(application)
  val sessionManager = SessionManager(application, runtimeInstaller)
  private val settingsRepo = SettingsRepository(application)

  val settings: StateFlow<TitanSettings> = settingsRepo.settingsFlow
    .stateIn(viewModelScope, SharingStarted.Eagerly, TitanSettings())

  val runtimeState: StateFlow<RuntimeState> = runtimeInstaller.state
  val installLogs: StateFlow<List<String>> = runtimeInstaller.installLogs
  val terminalOutputEvents: SharedFlow<PtyOutputChunk> = sessionManager.outputEvents

  private val _uiState = MutableStateFlow(WorkbenchUiState())
  val uiState: StateFlow<WorkbenchUiState> = _uiState.asStateFlow()

  private var autoSaveJob: Job? = null
  private var toastJob: Job? = null
  private var undoDeleteJob: Job? = null

  init {
    TerminalService.onStopAllCallback = { sessionManager.killAll() }
    viewModelScope.launch {
      projectRepo.ensureInitialized()
      refreshProjectsList()
      refreshDoctor()
      // Auto-install bundled Debian rootfs on first launch (or upgrade from unbundled APK)
      val initial = withContext(Dispatchers.IO) { runtimeInstaller.computeInitialState() }
      if (initial is RuntimeState.NotInstalled && !runtimeInstaller.isInstalling()) {
        runtimeInstaller.appendLog("First launch detected with bundled rootfs asset — starting automatic install.")
        startRuntimeInstall()
      }
    }
    viewModelScope.launch {
      settings.collectLatest { st ->
        sessionManager.configure(st.keepCpuAwake, st.showRealLinuxPath)
      }
    }
    viewModelScope.launch {
      languagePackManager.packs.collectLatest { packs ->
        _uiState.update {
          it.copy(
            languagePacks = packs,
            estimatedInstalledMb = languagePackManager.totalEstimatedInstalledMb(),
          )
        }
      }
    }
    viewModelScope.launch {
      sessionManager.sessions.collectLatest { list ->
        _uiState.update { st ->
          val active = if (list.any { it.id == st.activeTerminalId }) st.activeTerminalId else list.lastOrNull()?.id
          st.copy(terminalSessions = list, activeTerminalId = active)
        }
      }
    }
  }

  override fun onCleared() {
    TerminalService.onStopAllCallback = null
    sessionManager.dispose()
    super.onCleared()
  }

  fun updateSettings(transform: (TitanSettings) -> TitanSettings) {
    viewModelScope.launch { settingsRepo.update(transform) }
  }

  fun completeOnboarding() {
    updateSettings { it.copy(onboardingCompleted = true) }
  }

  fun setGlobalSettingsOpen(open: Boolean) {
    _uiState.update { it.copy(globalSettingsOpen = open) }
  }

  // --- Runtime & Doctor ---

  fun openDoctor() {
    refreshDoctor()
    _uiState.update { it.copy(doctorOpen = true) }
  }

  fun closeDoctor() {
    _uiState.update { it.copy(doctorOpen = false) }
  }

  fun refreshDoctor() {
    viewModelScope.launch(Dispatchers.IO) {
      val report = RuntimeDoctor.buildReport(getApplication(), BuildConfig.TITAN_VERSION, runtimeInstaller)
      _uiState.update { it.copy(doctorReport = report) }
    }
  }

  fun startRuntimeInstall() {
    viewModelScope.launch(Dispatchers.IO) {
      val res = runtimeInstaller.installFromBundledAsset()
      res.onSuccess { showToast("Linux runtime installed") }
        .onFailure { showToast("Runtime setup failed: ${it.message ?: "see Doctor log"}") }
      refreshDoctor()
    }
  }

  fun cancelRuntimeInstall() {
    runtimeInstaller.cancel()
  }

  fun getInstallLogText(): String = runtimeInstaller.readInstallLogText()

  fun repairRuntime() {
    viewModelScope.launch(Dispatchers.IO) {
      val ok = runtimeInstaller.hasBundledRootfsAsset()
      if (ok) {
        val res = runtimeInstaller.installFromBundledAsset()
        res.onSuccess { showToast("Runtime repair succeeded") }
          .onFailure { showToast("Runtime repair failed: ${it.message ?: "see Doctor log"}") }
      } else {
        runtimeInstaller.appendLog("Repair requested, but no bundled rootfs asset was found in assets/rootfs/.")
        showToast("No bundled rootfs in this build — see Doctor instructions")
      }
      refreshDoctor()
    }
  }

  fun resetRuntime() {
    viewModelScope.launch(Dispatchers.IO) {
      sessionManager.killAll()
      runtimeInstaller.resetRuntime()
      refreshDoctor()
      showToast("Linux runtime reset (projects preserved)")
    }
  }

  // --- Desktop & Projects ---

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

  fun createBlankOrTemplateProject(name: String, template: ProjectTemplate, emoji: String, colorHex: Long) {
    viewModelScope.launch {
      runCatching { projectRepo.createTemplateProject(name, template, emoji, colorHex) }
        .onSuccess { meta ->
          refreshProjectsList()
          openProject(meta.id)
        }
        .onFailure { showToast("Create failed: ${it.message}") }
    }
  }

  fun importSafFolderAsProject(treeUri: Uri) {
    viewModelScope.launch {
      _uiState.update { it.copy(desktopImportProgress = 0.05f to "Scanning folder…") }
      runCatching {
        SafStorageHelper.importFolderTree(getApplication(), projectRepo, treeUri) { count, name ->
          val frac = (count / (count + 20f)).coerceIn(0.05f, 0.95f)
          _uiState.update { it.copy(desktopImportProgress = frac to "Copying ($count): $name") }
        }
      }.onSuccess { report ->
        _uiState.update { it.copy(desktopImportProgress = null) }
        refreshProjectsList()
        openProject(report.project.id)
        showToast("Imported '${report.project.name}' (${report.importedCount} files, ${report.skippedCount} skipped)")
      }.onFailure { err ->
        _uiState.update { it.copy(desktopImportProgress = null) }
        showToast("Folder import failed: ${err.message}")
      }
    }
  }

  fun importZipAsNewProject(uri: Uri) {
    viewModelScope.launch {
      _uiState.update { it.copy(desktopImportProgress = 0.05f to "Reading ZIP archive…") }
      runCatching {
        projectRepo.importZipAsProject(uri) { pct ->
          _uiState.update { it.copy(desktopImportProgress = pct to "Importing ZIP (${(pct * 100).toInt()}%)…") }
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
      _uiState.update { it.copy(desktopImportProgress = 0.1f to "Cloning repository…") }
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
        .onFailure { showToast("Rename failed: ${it.message}") }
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
      val updated = projectRepo.updateProjectMeta(projectId) { it.copy(iconEmoji = emoji, colorHex = colorHex) }
      if (updated != null && _uiState.value.activeProject?.id == projectId) {
        _uiState.update { it.copy(activeProject = updated) }
      }
      refreshProjectsList()
    }
  }

  fun deleteProject(projectId: String) {
    viewModelScope.launch {
      val deleted = projectRepo.softDeleteProject(projectId) ?: return@launch
      if (_uiState.value.activeProject?.id == projectId) returnToDesktop() else refreshProjectsList()
      _uiState.update { it.copy(undoDeletedProject = deleted) }
      undoDeleteJob?.cancel()
      undoDeleteJob = viewModelScope.launch {
        delay(6_000)
        projectRepo.purgeSoftDeletedProject(deleted.id)
        _uiState.update { st -> if (st.undoDeletedProject?.id == deleted.id) st.copy(undoDeletedProject = null) else st }
      }
    }
  }

  fun undoDeleteProject() {
    val target = _uiState.value.undoDeletedProject ?: return
    undoDeleteJob?.cancel()
    viewModelScope.launch {
      projectRepo.restoreSoftDeletedProject(target)
      _uiState.update { it.copy(undoDeletedProject = null) }
      refreshProjectsList()
      showToast("Restored '${target.name}'")
    }
  }

  fun updateProjectEnvVars(newEnvVars: Map<String, String>) {
    val activeId = _uiState.value.activeProject?.id ?: return
    viewModelScope.launch {
      val updated = projectRepo.updateProjectMeta(activeId) { it.copy(envVars = newEnvVars) }
      if (updated != null) _uiState.update { it.copy(activeProject = updated) }
    }
  }

  fun openProject(projectId: String, startInTerminal: Boolean = false) {
    viewModelScope.launch {
      val meta = projectRepo.markOpened(projectId) ?: projectRepo.getProjectMeta(projectId) ?: return@launch
      workspaceRepo.bindProjectRoot(projectRepo.projectDir(meta.id), projectRepo.baselineDir(meta.id))
      workspaceRepo.ensureWorkspaceDirsOnly()
      val currentSettings = settings.value

      _uiState.update {
        it.copy(
          currentScreen = AppScreen.WORKSPACE,
          activeProject = meta,
          workspaceMainTab = if (startInTerminal) WorkspaceMainTab.TERMINAL else WorkspaceMainTab.CODEBASE,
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
          logs = emptyList(),
        )
      }

      val nodes = workspaceRepo.listAllNodes()
      _uiState.update { it.copy(nodes = nodes) }
      refreshDiagnosticsScmAndOutlines(nodes)

      val starterCandidates = listOf("index.mjs", "src/app.js", "index.html", "main.py", "README.md")
      val firstFile = starterCandidates.firstOrNull { cand -> nodes.any { !it.isDirectory && it.path == cand } }
        ?: nodes.firstOrNull { !it.isDirectory }?.path
      if (firstFile != null && !startInTerminal) openFile(firstFile, closeDrawer = false)

      val hasSessionForProject = sessionManager.sessions.value.any { it.projectId == meta.id }
      if (!hasSessionForProject) {
        createTerminalSession(currentSettings.defaultShellProfile)
      }
      appendLog("INFO", "Opened '${meta.name}' (${nodes.count { !it.isDirectory }} file(s))")
    }
  }

  fun returnToDesktop() {
    viewModelScope.launch {
      _uiState.value.tabs.filter { it.isDirty }.forEach { workspaceRepo.writeFile(it.path, it.content) }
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

  // --- Terminal Sessions (Single Real PTY / proot) ---

  private fun mergedEnvVars(): Map<String, String> =
    settings.value.envVars + (_uiState.value.activeProject?.envVars ?: emptyMap())

  fun createTerminalSession(profile: GuestShellProfile = settings.value.defaultShellProfile, initialCommand: String? = null) {
    val proj = _uiState.value.activeProject ?: return
    val hostDir = if (proj.isLinkedFolder && !proj.linkedHostPath.isNullOrBlank()) proj.linkedHostPath
    else projectRepo.projectDir(proj.id).absolutePath
    val overlayDir = if (proj.isLinkedFolder) projectRepo.overlayDir(proj.id).absolutePath else null
    val session = runCatching {
      sessionManager.createSession(
        profile = profile,
        projectId = proj.id,
        projectName = proj.name,
        projectHostDir = hostDir,
        overlayBaseDir = overlayDir,
        userEnvVars = mergedEnvVars(),
        initialCommand = initialCommand,
      )
    }.onFailure { showToast(it.message ?: "Unable to open terminal") }.getOrNull() ?: return
    _uiState.update { it.copy(activeTerminalId = session.id) }
  }

  fun selectTerminalSession(sessionId: String) {
    _uiState.update { it.copy(activeTerminalId = sessionId) }
  }

  fun renameTerminalSession(sessionId: String, newTitle: String) {
    sessionManager.renameSession(sessionId, newTitle)
  }

  fun duplicateTerminalSession(sessionId: String) {
    val copy = sessionManager.duplicateSession(sessionId, mergedEnvVars()) ?: return
    _uiState.update { it.copy(activeTerminalId = copy.id) }
  }

  fun restartTerminalSession(sessionId: String) {
    sessionManager.restartSession(sessionId, mergedEnvVars())
  }

  fun killTerminalSession(sessionId: String) {
    sessionManager.killSession(sessionId)
  }

  fun resizeTerminals(cols: Int, rows: Int) {
    sessionManager.resizeAll(cols, rows)
  }

  fun importTerminalThemeJson(uri: Uri) {
    viewModelScope.launch(Dispatchers.IO) {
      runCatching {
        val raw = getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
          ?: error("Could not read JSON")
        TerminalThemes.parseWindowsTerminalJson(raw).getOrThrow()
      }.onSuccess { scheme ->
        updateSettings { it.copy(terminalThemeId = TerminalThemeId.CAMPBELL) }
        showToast("Parsed theme '${scheme.name}'")
      }.onFailure { showToast("Theme import failed: ${it.message}") }
    }
  }

  // --- Run & Languages (Single real terminal execution) ---

  fun runActiveOrProject() {
    val active = _uiState.value.activeTab
    val proj = _uiState.value.activeProject ?: return
    if (active == null) {
      if (_uiState.value.nodes.any { it.path == "index.html" }) runHtmlPreview("index.html")
      else showToast("Open a file to run")
      return
    }
    saveActiveFile()
    val resolution = RunCommandMapper.resolve(active.path, settings.value.customRunMappings)
    when {
      resolution.previewType == PreviewType.HTML -> runHtmlPreview(active.path)
      resolution.previewType == PreviewType.MARKDOWN -> runMarkdownPreview(active.path, active.content)
      resolution.command != null -> {
        val reqLang = resolution.requiredLanguageId
        if (reqLang != null && reqLang != "bash" && reqLang != "pwsh" && !languagePackManager.isInstalled(reqLang)) {
          val pack = languagePackManager.packs.value.firstOrNull { it.id == reqLang }
          if (pack != null) {
            _uiState.update { it.copy(installPackPrompt = pack to active.path) }
            return
          }
        }
        runCommandInVisibleTerminal(proj, resolution.command)
      }
      else -> showToast(resolution.unsupportedMessage ?: "No run command configured.")
    }
  }

  private fun runCommandInVisibleTerminal(proj: ProjectMeta, command: String) {
    val hostDir = if (proj.isLinkedFolder && !proj.linkedHostPath.isNullOrBlank()) proj.linkedHostPath
    else projectRepo.projectDir(proj.id).absolutePath
    val overlayDir = if (proj.isLinkedFolder) projectRepo.overlayDir(proj.id).absolutePath else null
    val session = sessionManager.getOrCreateRunSession(
      profile = GuestShellProfile.BASH,
      projectId = proj.id,
      projectName = proj.name,
      projectHostDir = hostDir,
      overlayBaseDir = overlayDir,
      userEnvVars = mergedEnvVars(),
    )
    _uiState.update { it.copy(workspaceMainTab = WorkspaceMainTab.TERMINAL, activeTerminalId = session.id) }
    session.writeText("$command\r")
    appendLog("RUN", command)
  }

  fun installLanguagePack(packId: String, autoRunFileAfter: String? = null) {
    _uiState.update { it.copy(installPackPrompt = null) }
    val proj = _uiState.value.activeProject
    val cmd = languagePackManager.buildInstallCommand(packId, mirrorUrl = settings.value.packageMirrorUrl)
    if (proj == null) {
      showToast("Open a project to run: $cmd")
      return
    }
    languagePackManager.markInstalledFromRuntime(packId)
    val fullCmd = if (autoRunFileAfter != null) {
      val runCmd = RunCommandMapper.resolve(autoRunFileAfter, settings.value.customRunMappings).command
      if (runCmd != null) "$cmd && $runCmd" else cmd
    } else cmd
    runCommandInVisibleTerminal(proj, fullCmd)
  }

  fun removeLanguagePack(packId: String) {
    val proj = _uiState.value.activeProject
    val cmd = languagePackManager.buildRemoveCommand(packId)
    languagePackManager.markRemovedFromRuntime(packId)
    if (proj != null) runCommandInVisibleTerminal(proj, cmd)
    else showToast("Marked $packId removed")
  }

  fun importTitanPack(uri: Uri) {
    viewModelScope.launch {
      val res = getApplication<Application>().contentResolver.openInputStream(uri)?.use {
        languagePackManager.importOfflinePack(it)
      } ?: Result.failure(IllegalStateException("Unable to read .titanpack"))
      res.onSuccess { showToast("Imported ${it.id} v${it.version}") }
        .onFailure { showToast("Pack import failed: ${it.message}") }
    }
  }

  fun exportTitanPack(packId: String, uri: Uri) {
    viewModelScope.launch {
      val res = getApplication<Application>().contentResolver.openOutputStream(uri)?.use {
        languagePackManager.exportOfflinePack(packId, it)
      } ?: Result.failure(IllegalStateException("Unable to write .titanpack"))
      res.onSuccess { showToast("Exported ${it.id}.titanpack") }
        .onFailure { showToast("Pack export failed: ${it.message}") }
    }
  }

  fun dismissInstallPackPrompt() {
    _uiState.update { it.copy(installPackPrompt = null) }
  }

  fun runHtmlPreview(htmlPath: String = "index.html") {
    viewModelScope.launch {
      val html = _uiState.value.tabs.firstOrNull { it.path == htmlPath }?.content ?: workspaceRepo.readFile(htmlPath)
      if (html.isBlank()) {
        showToast("HTML file is empty")
        return@launch
      }
      _uiState.update {
        it.copy(htmlPreviewVisible = true, htmlPreviewTitle = htmlPath, htmlPreviewContent = html, drawerOpen = false)
      }
    }
  }

  private fun runMarkdownPreview(path: String, markdown: String) {
    val escaped = markdown.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val html = "<html><body style='background:#1e1e1e;color:#d4d4d4;font-family:sans-serif;padding:16px;white-space:pre-wrap;line-height:1.5;'>$escaped</body></html>"
    _uiState.update {
      it.copy(htmlPreviewVisible = true, htmlPreviewTitle = path, htmlPreviewContent = html, drawerOpen = false)
    }
  }

  fun closeHtmlPreview() {
    _uiState.update { it.copy(htmlPreviewVisible = false) }
  }

  // --- Explorer, Editor, Search, SCM ---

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
        if (syms.isNotEmpty()) outlines[node.path] = syms
        val baseline = workspaceRepo.readBaselineFile(node.path)
        if (baseline == null) changes.add(ScmFileChange(node.path, "A", "", currentText))
        else if (baseline != currentText) changes.add(ScmFileChange(node.path, "M", baseline, currentText))
      }

      val statusByPath = changes.associate { it.path to it.status }
      _uiState.update { st ->
        st.copy(
          nodes = nodes.map { n -> if (!n.isDirectory) n.copy(gitStatus = statusByPath[n.path]) else n },
          diagnostics = allDiagnostics,
          scmChanges = changes,
          fileOutlines = outlines,
        )
      }
    }
  }

  fun toggleDirExpanded(path: String) {
    val cur = _uiState.value.expandedDirs
    updateExpandedDirs(if (path in cur) cur - path else cur + path)
  }

  fun expandAllDirs() = updateExpandedDirs(_uiState.value.nodes.filter { it.isDirectory }.map { it.path }.toSet())
  fun collapseAllDirs() = updateExpandedDirs(emptySet())

  fun expandSubtreeDirs(dirPath: String, expand: Boolean) {
    val cur = _uiState.value.expandedDirs
    val sub = _uiState.value.nodes.filter { it.isDirectory && (it.path == dirPath || it.path.startsWith("$dirPath/")) }.map { it.path }.toSet()
    updateExpandedDirs(if (expand) cur + sub else cur - sub)
  }

  private fun updateExpandedDirs(next: Set<String>) {
    _uiState.update { it.copy(expandedDirs = next) }
    val projId = _uiState.value.activeProject?.id ?: return
    viewModelScope.launch { projectRepo.updateProjectMeta(projId) { it.copy(expandedDirs = next) } }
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
          val p = workspaceRepo.move(clip.path, targetFolder, resolution)
          _uiState.update { it.copy(treeClipboard = null) }
          p
        } else workspaceRepo.copyIntoFolder(clip.path, targetFolder, resolution)?.path
      }.onSuccess {
        if (targetFolder.isNotBlank()) updateExpandedDirs(_uiState.value.expandedDirs + targetFolder)
        refreshWorkspaceTree()
      }.onFailure { showToast("Paste failed: ${it.message}") }
    }
  }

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
            tabs = state.tabs.map { if (it.path == cleanPath && targetLine != null) it.copy(cursorIndex = offset, selectionEnd = offset) else it },
            scrollToLineRequest = targetLine?.let { it to System.nanoTime() },
          )
        }
        return@launch
      }
      val content = workspaceRepo.readFile(cleanPath)
      val offset = targetLine?.let { lineToOffset(content, it) } ?: 0
      val newTab = EditorTab(cleanPath, cleanPath.substringAfterLast('/'), content, content, cursorIndex = offset, selectionEnd = offset)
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

  fun selectTab(path: String) = _uiState.update { it.copy(activeTabPath = path, activeMatchIndex = 0) }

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

  fun closeOtherTabs(keepPath: String) = _uiState.update { s -> s.copy(tabs = s.tabs.filter { it.path == keepPath }, activeTabPath = keepPath) }

  fun closeSavedTabs() = _uiState.update { s ->
    val rem = s.tabs.filter { it.isDirty }
    s.copy(tabs = rem, activeTabPath = if (rem.any { it.path == s.activeTabPath }) s.activeTabPath else rem.firstOrNull()?.path)
  }

  fun toggleMaskEnv(path: String) = _uiState.update { s ->
    s.copy(tabs = s.tabs.map { if (it.path == path) it.copy(maskEnvValues = !it.maskEnvValues) else it })
  }

  fun onEditorContentChange(newText: String, cursor: Int, selectionEnd: Int) {
    val activePath = _uiState.value.activeTabPath ?: return
    _uiState.update { state ->
      state.copy(
        tabs = state.tabs.map { tab ->
          if (tab.path == activePath) {
            tab.copy(
              content = newText,
              cursorIndex = cursor,
              selectionEnd = selectionEnd,
              undoStack = if (tab.content != newText) (tab.undoStack + tab.content).takeLast(60) else tab.undoStack,
              redoStack = if (tab.content != newText) emptyList() else tab.redoStack,
            )
          } else tab
        }
      )
    }
    autoSaveJob?.cancel()
    autoSaveJob = viewModelScope.launch {
      delay(350)
      if (settings.value.autoSave) {
        workspaceRepo.writeFile(activePath, newText)
        _uiState.update { s -> s.copy(tabs = s.tabs.map { if (it.path == activePath && it.content == newText) it.copy(savedContent = newText) else it }) }
      }
      refreshDiagnosticsScmAndOutlines(_uiState.value.nodes)
    }
  }

  fun onEditorCursorChange(cursor: Int, selectionEnd: Int) {
    val activePath = _uiState.value.activeTabPath ?: return
    _uiState.update { s -> s.copy(tabs = s.tabs.map { if (it.path == activePath) it.copy(cursorIndex = cursor, selectionEnd = selectionEnd) else it }) }
  }

  fun saveActiveFile() {
    val tab = _uiState.value.activeTab ?: return
    viewModelScope.launch {
      workspaceRepo.writeFile(tab.path, tab.content)
      _uiState.update { s -> s.copy(tabs = s.tabs.map { if (it.path == tab.path) it.copy(savedContent = tab.content) else it }) }
      refreshDiagnosticsScmAndOutlines(_uiState.value.nodes)
      showToast("Saved ${tab.name}")
    }
  }

  fun undoActiveTab() {
    val tab = _uiState.value.activeTab ?: return
    val prev = tab.undoStack.lastOrNull() ?: return
    _uiState.update { s ->
      s.copy(tabs = s.tabs.map {
        if (it.path == tab.path) it.copy(content = prev, cursorIndex = prev.length.coerceAtMost(it.cursorIndex), selectionEnd = prev.length.coerceAtMost(it.cursorIndex), undoStack = it.undoStack.dropLast(1), redoStack = (it.redoStack + it.content).takeLast(60))
        else it
      })
    }
  }

  fun redoActiveTab() {
    val tab = _uiState.value.activeTab ?: return
    val next = tab.redoStack.lastOrNull() ?: return
    _uiState.update { s ->
      s.copy(tabs = s.tabs.map {
        if (it.path == tab.path) it.copy(content = next, cursorIndex = next.length.coerceAtMost(it.cursorIndex), selectionEnd = next.length.coerceAtMost(it.cursorIndex), undoStack = (it.undoStack + it.content).takeLast(60), redoStack = it.redoStack.dropLast(1))
        else it
      })
    }
  }

  fun toggleFoldLine(line: Int) {
    val tab = _uiState.value.activeTab ?: return
    _uiState.update { s ->
      s.copy(tabs = s.tabs.map {
        if (it.path == tab.path) it.copy(foldedLines = if (line in it.foldedLines) it.foldedLines - line else it.foldedLines + line)
        else it
      })
    }
  }

  fun selectActivityTab(tab: ActivityTab, isWideLayout: Boolean) {
    _uiState.update { state ->
      if (isWideLayout) state.copy(activeSidebarTab = tab, desktopSidebarVisible = if (state.activeSidebarTab == tab) !state.desktopSidebarVisible else true)
      else state.copy(activeSidebarTab = tab, drawerOpen = if (state.activeSidebarTab == tab) !state.drawerOpen else true)
    }
  }

  fun setDrawerOpen(open: Boolean) = _uiState.update { it.copy(drawerOpen = open) }

  fun openBottomPanel(tab: BottomPanelTab) = _uiState.update {
    it.copy(workspaceMainTab = WorkspaceMainTab.CODEBASE, bottomPanelOpen = true, bottomPanelTab = tab)
  }

  fun toggleBottomPanel(preferredTab: BottomPanelTab = BottomPanelTab.PROBLEMS) = _uiState.update {
    if (it.bottomPanelOpen) it.copy(bottomPanelOpen = false)
    else it.copy(workspaceMainTab = WorkspaceMainTab.CODEBASE, bottomPanelOpen = true, bottomPanelTab = preferredTab)
  }

  fun setBottomPanelFraction(fraction: Float) = _uiState.update { it.copy(bottomPanelFraction = fraction.coerceIn(0.24f, 0.9f)) }
  fun toggleFindBar() = _uiState.update { it.copy(findVisible = !it.findVisible, activeMatchIndex = 0) }
  fun setFindQuery(q: String) = _uiState.update { it.copy(findQuery = q, activeMatchIndex = 0) }
  fun setReplaceText(r: String) = _uiState.update { it.copy(replaceText = r) }
  fun toggleFindRegex() = _uiState.update { it.copy(findRegex = !it.findRegex, activeMatchIndex = 0) }
  fun toggleFindCase() = _uiState.update { it.copy(findCaseSensitive = !it.findCaseSensitive, activeMatchIndex = 0) }
  fun toggleFindShowReplace() = _uiState.update { it.copy(findShowReplace = !it.findShowReplace) }

  fun navigateFindMatch(delta: Int) {
    val st = _uiState.value; val tab = st.activeTab ?: return
    val matches = SyntaxHighlighter.findMatchRanges(tab.content, st.findQuery, st.findRegex, st.findCaseSensitive)
    if (matches.isEmpty()) return
    val nextIdx = (st.activeMatchIndex + delta).mod(matches.size)
    val (line, _) = offsetToLineCol(tab.content, matches[nextIdx].first)
    _uiState.update { it.copy(activeMatchIndex = nextIdx, scrollToLineRequest = line to System.nanoTime()) }
  }

  fun replaceCurrentMatch() {
    val st = _uiState.value; val tab = st.activeTab ?: return
    val matches = SyntaxHighlighter.findMatchRanges(tab.content, st.findQuery, st.findRegex, st.findCaseSensitive)
    if (matches.isEmpty()) return
    val range = matches[st.activeMatchIndex.coerceIn(0, matches.lastIndex)]
    val updated = tab.content.replaceRange(range.first, range.last + 1, st.replaceText)
    onEditorContentChange(updated, range.first + st.replaceText.length, range.first + st.replaceText.length)
  }

  fun replaceAllMatches() {
    val st = _uiState.value; val tab = st.activeTab ?: return
    if (st.findQuery.isEmpty()) return
    val opts = if (st.findCaseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
    val rx = runCatching { if (st.findRegex) Regex(st.findQuery, opts) else Regex(Regex.escape(st.findQuery), opts) }.getOrNull() ?: return
    val updated = rx.replace(tab.content, Regex.escapeReplacement(st.replaceText))
    onEditorContentChange(updated, tab.cursorIndex.coerceAtMost(updated.length), tab.cursorIndex.coerceAtMost(updated.length))
  }

  fun openCommandPalette(initialQuery: String = "") = _uiState.update { it.copy(commandPaletteOpen = true, commandPaletteInitialQuery = initialQuery) }
  fun closeCommandPalette() = _uiState.update { it.copy(commandPaletteOpen = false) }
  fun setGoToLineOpen(open: Boolean) = _uiState.update { it.copy(goToLineOpen = open) }

  fun jumpToLine(line: Int) {
    val tab = _uiState.value.activeTab ?: return
    val safe = line.coerceAtLeast(1)
    val offset = lineToOffset(tab.content, safe)
    _uiState.update { st ->
      st.copy(goToLineOpen = false, tabs = st.tabs.map { if (it.path == tab.path) it.copy(cursorIndex = offset, selectionEnd = offset) else it }, scrollToLineRequest = safe to System.nanoTime())
    }
  }

  fun createFile(parentPath: String, name: String) = viewModelScope.launch {
    runCatching { workspaceRepo.createFile(parentPath, name) }
      .onSuccess { node -> if (parentPath.isNotBlank()) updateExpandedDirs(_uiState.value.expandedDirs + parentPath); refreshWorkspaceTree(); openFile(node.path) }
      .onFailure { showToast("Error: ${it.message}") }
  }

  fun createFolder(parentPath: String, name: String) = viewModelScope.launch {
    runCatching { workspaceRepo.createFolder(parentPath, name) }
      .onSuccess { node -> updateExpandedDirs(_uiState.value.expandedDirs + node.path + if (parentPath.isNotBlank()) setOf(parentPath) else emptySet()); refreshWorkspaceTree() }
      .onFailure { showToast("Error: ${it.message}") }
  }

  fun renameNode(path: String, newName: String) = viewModelScope.launch {
    runCatching { workspaceRepo.rename(path, newName) }
      .onSuccess { newPath ->
        _uiState.update { s -> s.copy(tabs = s.tabs.map { if (it.path == path) it.copy(path = newPath, name = newPath.substringAfterLast('/')) else it }, activeTabPath = if (s.activeTabPath == path) newPath else s.activeTabPath) }
        refreshWorkspaceTree()
      }
      .onFailure { showToast("Rename failed: ${it.message}") }
  }

  fun duplicateNode(path: String) = viewModelScope.launch {
    runCatching { workspaceRepo.duplicate(path) }.onSuccess { node -> refreshWorkspaceTree(); if (!node.isDirectory) openFile(node.path, closeDrawer = false) }
  }

  fun deleteNode(path: String) = viewModelScope.launch {
    workspaceRepo.delete(path)
    _uiState.update { s ->
      val rem = s.tabs.filterNot { it.path == path || it.path.startsWith("$path/") }
      s.copy(tabs = rem, activeTabPath = if (rem.any { it.path == s.activeTabPath }) s.activeTabPath else rem.firstOrNull()?.path)
    }
    refreshWorkspaceTree()
  }

  fun moveNode(sourcePath: String, targetFolderPath: String, resolution: ConflictResolution) = viewModelScope.launch {
    runCatching { workspaceRepo.move(sourcePath, targetFolderPath, resolution) }
      .onSuccess { newPath ->
        _uiState.update { s -> s.copy(tabs = s.tabs.map { if (it.path == sourcePath) it.copy(path = newPath, name = newPath.substringAfterLast('/')) else it }, activeTabPath = if (s.activeTabPath == sourcePath) newPath else s.activeTabPath) }
        if (targetFolderPath.isNotBlank()) updateExpandedDirs(_uiState.value.expandedDirs + targetFolderPath)
        refreshWorkspaceTree()
      }
  }

  fun importZip(uri: Uri) = viewModelScope.launch {
    runCatching { workspaceRepo.importZipIntoCurrentWorkspace(uri) }
      .onSuccess { count -> refreshWorkspaceTree(); showToast("Imported $count file(s)") }
      .onFailure { showToast("ZIP import failed: ${it.message}") }
  }

  fun exportZip(uri: Uri) = viewModelScope.launch {
    val count = workspaceRepo.exportZip(uri)
    showToast("Exported $count file(s) to ZIP")
  }

  fun importDeviceFolder(treeUri: Uri) = viewModelScope.launch {
    val count = workspaceRepo.importDeviceFolder(treeUri)
    refreshWorkspaceTree()
    showToast("Imported $count file(s) from device folder")
  }

  fun runWorkspaceSearch(query: String, isRegex: Boolean, caseSensitive: Boolean, wholeWord: Boolean, includeGlob: String, excludeGlob: String) {
    if (query.isBlank()) { _uiState.update { it.copy(searchResults = emptyList()) }; return }
    viewModelScope.launch(Dispatchers.IO) {
      val pat = (if (wholeWord) "\\b" else "") + (if (isRegex) query else Regex.escape(query)) + (if (wholeWord) "\\b" else "")
      val rx = runCatching { Regex(pat, if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)) }.getOrNull() ?: return@launch
      val open = _uiState.value.tabs.associateBy { it.path }
      val results = _uiState.value.nodes.filter { !it.isDirectory }.mapNotNull { node ->
        val txt = open[node.path]?.content ?: workspaceRepo.readFile(node.path)
        val hits = txt.lineSequence().mapIndexedNotNull { i, l -> if (rx.containsMatchIn(l)) SearchMatchLine(i + 1, l.trim().take(100)) else null }.toList()
        if (hits.isNotEmpty()) SearchFileResult(node.path, hits) else null
      }
      _uiState.update { it.copy(searchResults = results) }
    }
  }

  fun toggleStagePath(path: String) = _uiState.update { s -> s.copy(stagedPaths = if (path in s.stagedPaths) s.stagedPaths - path else s.stagedPaths + path) }
  fun stageAll() = _uiState.update { s -> s.copy(stagedPaths = s.scmChanges.map { it.path }.toSet()) }

  fun commitStaged(message: String) {
    val clean = message.trim(); if (clean.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
      workspaceRepo.syncBaselineFromWorkspace()
      val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
      val commit = LocalCommit(UUID.randomUUID().toString().take(7), clean, ts, _uiState.value.scmChanges.size)
      _uiState.update { it.copy(stagedPaths = emptySet(), commitHistory = listOf(commit) + it.commitHistory) }
      refreshDiagnosticsScmAndOutlines(_uiState.value.nodes)
      showToast("Committed ${commit.id}")
    }
  }

  fun appendLog(level: String, message: String) {
    val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    _uiState.update { it.copy(logs = (it.logs + WorkbenchLogEntry(ts, level, message)).takeLast(300)) }
  }

  fun clearLogs() = _uiState.update { it.copy(logs = emptyList()) }

  fun showToast(msg: String) {
    _uiState.update { it.copy(statusToast = msg) }
    toastJob?.cancel()
    toastJob = viewModelScope.launch {
      delay(2800)
      _uiState.update { if (it.statusToast == msg) it.copy(statusToast = null) else it }
    }
  }
}
