package com.example

import android.os.Bundle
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
      var showSplash by remember { mutableStateOf(true) }

      LaunchedEffect(Unit) {
        delay(600)
        showSplash = false
      }

      val importZipAsProjectLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) workbenchViewModel.importZipAsNewProject(uri)
      }
      var pendingExportProjectId by remember { mutableStateOf<String?>(null) }
      val exportProjectZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val pid = pendingExportProjectId
        pendingExportProjectId = null
        if (uri != null && pid != null) {
          workbenchViewModel.exportProjectZip(pid, uri)
        }
      }

      TitanCodeTheme(themeId = settings.themeId) {
        Box(modifier = Modifier.fillMaxSize()) {
          when (state.currentScreen) {
            AppScreen.DESKTOP -> {
              DesktopScreen(
                projects = state.projects,
                sortOrder = state.projectSortOrder,
                gridLayout = state.desktopGridLayout,
                importProgress = state.desktopImportProgress,
                onChangeSort = { workbenchViewModel.setProjectSortOrder(it) },
                onToggleLayout = { workbenchViewModel.toggleDesktopLayout() },
                onOpenProject = { workbenchViewModel.openProject(it) },
                onCreateBlankOrTemplate = { name, tpl, emoji, color ->
                  workbenchViewModel.createBlankOrTemplateProject(name, tpl, emoji, color)
                },
                onUploadZipProject = {
                  importZipAsProjectLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed"))
                },
                onCloneGitUrl = { url, customName ->
                  workbenchViewModel.cloneGitUrlAsProject(url, customName)
                },
                onRenameProject = { id, newName -> workbenchViewModel.renameProject(id, newName) },
                onDuplicateProject = { id -> workbenchViewModel.duplicateProject(id) },
                onExportProjectZip = { id ->
                  pendingExportProjectId = id
                  val name = state.projects.firstOrNull { it.meta.id == id }?.meta?.name ?: "project"
                  exportProjectZipLauncher.launch("${name.replace(' ', '_')}.zip")
                },
                onUpdateIconColor = { id, emoji, color ->
                  workbenchViewModel.updateProjectIconColor(id, emoji, color)
                },
                onDeleteProject = { id -> workbenchViewModel.deleteProject(id) },
                onOpenGlobalSettings = { workbenchViewModel.setGlobalSettingsOpen(true) },
              )
            }
            AppScreen.WORKSPACE -> {
              TitanWorkbenchScreen(viewModel = workbenchViewModel)
            }
          }

          if (state.globalSettingsOpen) {
            val tokens = TitanTheme.tokens
            Dialog(
              onDismissRequest = { workbenchViewModel.setGlobalSettingsOpen(false) },
              properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
              Surface(
                modifier = Modifier
                  .fillMaxWidth(0.94f)
                  .fillMaxHeight(0.88f),
                shape = RoundedCornerShape(10.dp),
                color = tokens.bgSidebar,
              ) {
                Column(modifier = Modifier.fillMaxSize()) {
                  SettingsSidebarView(
                    settings = settings,
                    activeProjectName = null,
                    projectEnvVars = emptyMap(),
                    languagePacks = state.languagePacks,
                    packsStorageBytes = state.packsStorageBytes,
                    onUpdateSettings = { workbenchViewModel.updateSettings(it) },
                    onUpdateProjectEnvVars = {},
                    onInstallLanguagePack = { workbenchViewModel.installLanguagePack(it) },
                    onRemoveLanguagePack = { workbenchViewModel.removeLanguagePack(it) },
                    onReconnectTerminals = { workbenchViewModel.setGlobalSettingsOpen(false) },
                    modifier = Modifier.weight(1f),
                  )
                  HorizontalDivider(color = tokens.border, thickness = 1.dp)
                  Box(
                    modifier = Modifier
                      .fillMaxWidth()
                      .background(tokens.bgSidebar)
                      .padding(horizontal = 12.dp, vertical = 4.dp),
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

          AnimatedVisibility(
            visible = showSplash,
            enter = fadeIn(),
            exit = fadeOut(),
          ) {
            TitanSplashScreen()
          }
        }
      }
    }
  }
}
