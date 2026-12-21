package com.example

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.projects.DesktopScreen
import com.example.run.SettingsSidebarView
import com.example.runtime.RuntimeDoctor
import com.example.runtime.RuntimeState
import com.example.ui.DoctorScreenDialog
import com.example.ui.OnboardingScreen
import com.example.ui.RuntimeInstallOverlay
import com.example.ui.theme.TitanCodeTheme
import com.example.ui.theme.TitanSplashScreen
import com.example.ui.theme.TitanTheme
import com.example.workbench.AppScreen
import com.example.workbench.TitanWorkbenchScreen
import com.example.workbench.WorkbenchViewModel
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val workbenchViewModel: WorkbenchViewModel = viewModel()
      val state by workbenchViewModel.uiState.collectAsState()
      val settings by workbenchViewModel.settings.collectAsState()
      val runtimeState by workbenchViewModel.runtimeState.collectAsState()
      val installLogs by workbenchViewModel.installLogs.collectAsState()
      var showSplash by remember { mutableStateOf(true) }

      LaunchedEffect(Unit) {
        delay(500)
        showSplash = false
      }

      val notifPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }
      val importSafFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) workbenchViewModel.importSafFolderAsProject(uri)
      }
      val importZipAsProjectLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) workbenchViewModel.importZipAsNewProject(uri)
      }
      var pendingExportProjectId by remember { mutableStateOf<String?>(null) }
      val exportProjectZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val pid = pendingExportProjectId; pendingExportProjectId = null
        if (uri != null && pid != null) workbenchViewModel.exportProjectZip(pid, uri)
      }
      val importThemeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) workbenchViewModel.importTerminalThemeJson(uri)
      }

      TitanCodeTheme(themeId = settings.themeId) {
        Box(modifier = Modifier.fillMaxSize()) {
          if (!settings.onboardingCompleted) {
            OnboardingScreen(
              runtimeState = runtimeState,
              phantomGuide = remember { RuntimeDoctor.phantomProcessGuideForSdk(Build.VERSION.SDK_INT) },
              onStartInstall = { workbenchViewModel.startRuntimeInstall() },
              onCancelInstall = { workbenchViewModel.cancelRuntimeInstall() },
              onRequestNotifications = {
                if (Build.VERSION.SDK_INT >= 33) {
                  notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
              },
              onOpenBatterySettings = {
                runCatching {
                  val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                  }
                  startActivity(intent)
                }
              },
              onComplete = { workbenchViewModel.completeOnboarding() },
            )
          } else {
            when (state.currentScreen) {
              AppScreen.DESKTOP -> {
                DesktopScreen(
                  projects = state.projects,
                  sortOrder = state.projectSortOrder,
                  gridLayout = state.desktopGridLayout,
                  importProgress = state.desktopImportProgress,
                  onChangeSort = { workbenchViewModel.setProjectSortOrder(it) },
                  onToggleLayout = { workbenchViewModel.toggleDesktopLayout() },
                  onOpenProject = { workbenchViewModel.openProject(it, startInTerminal = false) },
                  onOpenProjectTerminal = { workbenchViewModel.openProject(it, startInTerminal = true) },
                  onCreateBlankOrTemplate = { name, tpl, emoji, color ->
                    workbenchViewModel.createBlankOrTemplateProject(name, tpl, emoji, color)
                  },
                  onImportSafFolder = { importSafFolderLauncher.launch(null) },
                  onUploadZipProject = {
                    importZipAsProjectLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed"))
                  },
                  onCloneGitUrl = { url, customName -> workbenchViewModel.cloneGitUrlAsProject(url, customName) },
                  onRenameProject = { id, newName -> workbenchViewModel.renameProject(id, newName) },
                  onDuplicateProject = { id -> workbenchViewModel.duplicateProject(id) },
                  onExportProjectZip = { id ->
                    pendingExportProjectId = id
                    val name = state.projects.firstOrNull { it.meta.id == id }?.meta?.name ?: "project"
                    exportProjectZipLauncher.launch("${name.replace(' ', '_')}.zip")
                  },
                  onUpdateIconColor = { id, emoji, color -> workbenchViewModel.updateProjectIconColor(id, emoji, color) },
                  onDeleteProject = { id -> workbenchViewModel.deleteProject(id) },
                  undoDeletedProject = state.undoDeletedProject,
                  onUndoDelete = { workbenchViewModel.undoDeleteProject() },
                  onOpenGlobalSettings = { workbenchViewModel.setGlobalSettingsOpen(true) },
                )
              }
              AppScreen.WORKSPACE -> {
                TitanWorkbenchScreen(viewModel = workbenchViewModel)
              }
            }
          }

          if (state.globalSettingsOpen) {
            val tokens = TitanTheme.tokens
            Dialog(
              onDismissRequest = { workbenchViewModel.setGlobalSettingsOpen(false) },
              properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
              Surface(
                modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.88f),
                shape = RoundedCornerShape(10.dp),
                color = tokens.bgSidebar,
              ) {
                Column(modifier = Modifier.fillMaxSize()) {
                  SettingsSidebarView(
                    settings = settings,
                    activeProjectName = null,
                    projectEnvVars = emptyMap(),
                    onUpdateSettings = { workbenchViewModel.updateSettings(it) },
                    onUpdateProjectEnvVars = {},
                    onOpenDoctor = {
                      workbenchViewModel.setGlobalSettingsOpen(false)
                      workbenchViewModel.openDoctor()
                    },
                    onOpenLanguages = {
                      workbenchViewModel.setGlobalSettingsOpen(false)
                      workbenchViewModel.showToast("Open any project to manage Languages & Tools in the terminal.")
                    },
                    onImportThemeJson = { importThemeLauncher.launch(arrayOf("application/json", "*/*")) },
                    modifier = Modifier.weight(1f),
                  )
                  HorizontalDivider(color = tokens.border)
                  Box(
                    modifier = Modifier.fillMaxWidth().background(tokens.bgSidebar).padding(horizontal = 12.dp, vertical = 4.dp),
                    contentAlignment = Alignment.CenterEnd,
                  ) {
                    TextButton(onClick = { workbenchViewModel.setGlobalSettingsOpen(false) }) {
                      Text("Done", color = tokens.accent, fontSize = 13.sp)
                    }
                  }
                }
              }
            }
          }

          val installingState = runtimeState as? RuntimeState.Installing
          if (installingState != null && !state.doctorOpen && settings.onboardingCompleted) {
            RuntimeInstallOverlay(
              progress = installingState.progress,
              installLogs = installLogs,
              onOpenDoctor = { workbenchViewModel.openDoctor() },
              onCancel = { workbenchViewModel.cancelRuntimeInstall() },
            )
          }

          if (state.doctorOpen && state.doctorReport != null) {
            DoctorScreenDialog(
              report = state.doctorReport!!,
              runtimeState = runtimeState,
              installLogs = installLogs,
              envKeys = (settings.envVars.keys + (state.activeProject?.envVars?.keys ?: emptySet())).sorted(),
              onRefresh = { workbenchViewModel.refreshDoctor() },
              onInstallRuntimeNow = { workbenchViewModel.startRuntimeInstall() },
              onCancelInstall = { workbenchViewModel.cancelRuntimeInstall() },
              onGetFullInstallLog = { workbenchViewModel.getInstallLogText() },
              onRepairRuntime = { workbenchViewModel.repairRuntime() },
              onResetRuntime = { workbenchViewModel.resetRuntime() },
              onShowToast = { workbenchViewModel.showToast(it) },
              onDismiss = { workbenchViewModel.closeDoctor() },
            )
          }

          AnimatedVisibility(visible = showSplash, enter = fadeIn(), exit = fadeOut()) {
            TitanSplashScreen()
          }
        }
      }
    }
  }
}
