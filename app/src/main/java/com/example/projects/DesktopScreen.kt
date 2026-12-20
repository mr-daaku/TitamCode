package com.example.projects

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.fs.FileTypeCatalog
import com.example.fs.NameValidator
import com.example.fs.ValidationResult
import com.example.ui.theme.TitanBrandLogoMark
import com.example.ui.theme.TitanTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val projectEmojiChoices = listOf("⚡", "🚀", "🌐", "🐍", "📦", "🔐", "🧪", "💎", "🛠️", "📝")
private val projectColorChoices = listOf(
  0xFF007ACC,
  0xFF23D18B,
  0xFFCB3837,
  0xFF7F52FF,
  0xFFECD53F,
  0xFFF54D27,
  0xFF38BDF8,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DesktopScreen(
  projects: List<ProjectSummary>,
  sortOrder: ProjectSortOrder,
  gridLayout: Boolean,
  importProgress: Pair<Float, String>?,
  onChangeSort: (ProjectSortOrder) -> Unit,
  onToggleLayout: () -> Unit,
  onOpenProject: (String) -> Unit,
  onOpenProjectTerminal: (String) -> Unit,
  onCreateBlankOrTemplate: (name: String, template: ProjectTemplate, emoji: String, colorHex: Long) -> Unit,
  onImportSafFolder: () -> Unit,
  onUploadZipProject: () -> Unit,
  onCloneGitUrl: (url: String, customName: String?) -> Unit,
  onRenameProject: (projectId: String, newName: String) -> Unit,
  onDuplicateProject: (projectId: String) -> Unit,
  onExportProjectZip: (projectId: String) -> Unit,
  onUpdateIconColor: (projectId: String, emoji: String, colorHex: Long) -> Unit,
  onDeleteProject: (projectId: String) -> Unit,
  undoDeletedProject: ProjectMeta?,
  onUndoDelete: () -> Unit,
  onOpenGlobalSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  var searchQuery by remember { mutableStateOf("") }
  var sortMenuOpen by remember { mutableStateOf(false) }
  var newProjectSheetOpen by remember { mutableStateOf(false) }
  var renameTarget by remember { mutableStateOf<ProjectMeta?>(null) }
  var iconColorTarget by remember { mutableStateOf<ProjectMeta?>(null) }
  var deleteTarget by remember { mutableStateOf<ProjectMeta?>(null) }
  var timestampTooltipTarget by remember { mutableStateOf<ProjectMeta?>(null) }
  var linkedFolderInfoOpen by remember { mutableStateOf(false) }

  val filtered = remember(projects, searchQuery) {
    val q = searchQuery.trim().lowercase()
    if (q.isEmpty()) projects else projects.filter { it.meta.name.lowercase().contains(q) }
  }
  val existingNames = remember(projects) { projects.map { it.meta.name } }

  Scaffold(
    modifier = modifier
      .fillMaxSize()
      .background(tokens.bgEditor)
      .statusBarsPadding()
      .navigationBarsPadding(),
    containerColor = tokens.bgEditor,
    floatingActionButton = {
      FloatingActionButton(
        onClick = { newProjectSheetOpen = true },
        containerColor = tokens.accent,
        contentColor = tokens.fgStatusBar,
        modifier = Modifier.testTag("desktop_new_project_fab"),
      ) {
        Icon(Icons.Filled.Add, contentDescription = "New Project")
      }
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
      // Desktop Header with {t:} Brand Logo & Version Chip
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          TitanBrandLogoMark(size = 36.dp)
          Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = "TitanCode",
                color = tokens.fgActive,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
              )
              Box(
                modifier = Modifier
                  .clip(RoundedCornerShape(999.dp))
                  .background(tokens.accent.copy(alpha = 0.18f))
                  .border(1.dp, tokens.accent.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
                  .padding(horizontal = 7.dp, vertical = 2.dp),
              ) {
                Text("v${BuildConfig.TITAN_VERSION}", color = tokens.accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
              }
            }
            Text("Projects Desktop · ${projects.size} workspace(s)", color = tokens.fgMuted, fontSize = 11.sp)
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = onToggleLayout, modifier = Modifier.testTag("desktop_toggle_layout")) {
            Icon(
              imageVector = if (gridLayout) Icons.Filled.ViewList else Icons.Filled.GridView,
              contentDescription = if (gridLayout) "Switch to list view" else "Switch to grid view",
              tint = tokens.fg,
              modifier = Modifier.size(20.dp),
            )
          }
          Box {
            IconButton(onClick = { sortMenuOpen = true }, modifier = Modifier.testTag("desktop_sort_btn")) {
              Icon(Icons.Filled.Sort, contentDescription = "Sort projects", tint = tokens.fg, modifier = Modifier.size(20.dp))
            }
            DropdownMenu(
              expanded = sortMenuOpen,
              onDismissRequest = { sortMenuOpen = false },
              modifier = Modifier.background(tokens.bgSidebar),
            ) {
              ProjectSortOrder.entries.forEach { order ->
                DropdownMenuItem(
                  text = {
                    Text(
                      text = if (order == sortOrder) "✓ ${order.label}" else order.label,
                      color = if (order == sortOrder) tokens.accent else tokens.fg,
                    )
                  },
                  onClick = {
                    sortMenuOpen = false
                    onChangeSort(order)
                  },
                )
              }
            }
          }
          IconButton(onClick = onOpenGlobalSettings, modifier = Modifier.testTag("desktop_settings_btn")) {
            Icon(Icons.Filled.Settings, contentDescription = "Global Settings", tint = tokens.fg, modifier = Modifier.size(20.dp))
          }
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      // Search + Quick New Project Row
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(6.dp))
            .background(tokens.bgInput)
            .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(Icons.Filled.Search, contentDescription = null, tint = tokens.fgMuted, modifier = Modifier.size(16.dp))
          Box(modifier = Modifier.weight(1f)) {
            if (searchQuery.isEmpty()) Text("Search projects…", color = tokens.fgMuted, fontSize = 13.sp)
            BasicTextField(
              value = searchQuery,
              onValueChange = { searchQuery = it },
              singleLine = true,
              cursorBrush = SolidColor(tokens.accent),
              textStyle = TextStyle(color = tokens.fg, fontSize = 13.sp),
              modifier = Modifier.fillMaxWidth().testTag("desktop_search_input"),
            )
          }
          if (searchQuery.isNotEmpty()) {
            Icon(
              Icons.Filled.Close,
              contentDescription = "Clear search",
              tint = tokens.fgMuted,
              modifier = Modifier.size(16.dp).clickable { searchQuery = "" },
            )
          }
        }

        Row(
          modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(6.dp))
            .background(tokens.accent)
            .clickable { newProjectSheetOpen = true }
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .testTag("desktop_new_project_btn"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(Icons.Filled.Add, contentDescription = null, tint = tokens.fgStatusBar, modifier = Modifier.size(16.dp))
          Text("New", color = tokens.fgStatusBar, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
      }

      if (importProgress != null) {
        Spacer(modifier = Modifier.height(10.dp))
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(tokens.bgSidebar)
            .border(1.dp, tokens.border, RoundedCornerShape(6.dp))
            .padding(10.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(importProgress.second, color = tokens.fgActive, fontSize = 12.sp)
          LinearProgressIndicator(
            progress = { importProgress.first.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            color = tokens.accent,
          )
        }
      }

      if (undoDeletedProject != null) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(tokens.bgSidebar)
            .border(1.dp, tokens.accent, RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Deleted '${undoDeletedProject.name}'", color = tokens.fg, fontSize = 12.sp)
          TextButton(onClick = onUndoDelete) {
            Text("UNDO", color = tokens.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
          }
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      if (filtered.isEmpty()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
          Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TitanBrandLogoMark(size = 64.dp)
            Text(
              text = if (projects.isEmpty()) "Create your first project" else "No matching projects",
              color = tokens.fgActive,
              fontSize = 16.sp,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = "Start with a Blank (0-file) workspace, a starter template, a ZIP archive, or a Git URL.",
              color = tokens.fgMuted,
              fontSize = 12.sp,
            )
            Box(
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(6.dp))
                .background(tokens.accent)
                .clickable { newProjectSheetOpen = true }
                .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
              Text("＋ New Project", color = tokens.fgStatusBar, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
          }
        }
      } else {
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
          val cols = if (!gridLayout) 1 else if (maxWidth >= 720.dp) 3 else 2
          val rows = remember(filtered, cols) { filtered.chunked(cols) }

          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            items(rows) { rowItems ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                rowItems.forEach { summary ->
                  ProjectCard(
                    summary = summary,
                    onOpen = { onOpenProject(summary.meta.id) },
                    onOpenTerminal = { onOpenProjectTerminal(summary.meta.id) },
                    onShowLinkedInfo = { linkedFolderInfoOpen = true },
                    onRename = { renameTarget = summary.meta },
                    onDuplicate = { onDuplicateProject(summary.meta.id) },
                    onExportZip = { onExportProjectZip(summary.meta.id) },
                    onChangeIconColor = { iconColorTarget = summary.meta },
                    onDelete = { deleteTarget = summary.meta },
                    onShowTimestampDetail = { timestampTooltipTarget = summary.meta },
                    modifier = Modifier.weight(1f),
                  )
                }
                repeat(cols - rowItems.size) {
                  Spacer(modifier = Modifier.weight(1f))
                }
              }
            }
            item { Spacer(modifier = Modifier.height(72.dp)) }
          }
        }
      }
    }
  }

  if (newProjectSheetOpen) {
    NewProjectDialog(
      existingNames = existingNames,
      onDismiss = { newProjectSheetOpen = false },
      onCreateBlankOrTemplate = { name, template, emoji, color ->
        newProjectSheetOpen = false
        onCreateBlankOrTemplate(name, template, emoji, color)
      },
      onPickFolder = {
        newProjectSheetOpen = false
        onImportSafFolder()
      },
      onPickZip = {
        newProjectSheetOpen = false
        onUploadZipProject()
      },
      onCloneGit = { url, customName ->
        newProjectSheetOpen = false
        onCloneGitUrl(url, customName)
      },
    )
  }

  renameTarget?.let { meta ->
    ProjectRenameDialog(
      meta = meta,
      existingNames = existingNames,
      onDismiss = { renameTarget = null },
      onConfirm = { nextName ->
        renameTarget = null
        onRenameProject(meta.id, nextName)
      },
    )
  }

  iconColorTarget?.let { meta ->
    ProjectIconColorDialog(
      meta = meta,
      onDismiss = { iconColorTarget = null },
      onConfirm = { emoji, colorHex ->
        iconColorTarget = null
        onUpdateIconColor(meta.id, emoji, colorHex)
      },
    )
  }

  deleteTarget?.let { meta ->
    AlertDialog(
      onDismissRequest = { deleteTarget = null },
      containerColor = tokens.bgSidebar,
      title = { Text("Delete '${meta.name}'?", color = tokens.fgActive, fontSize = 16.sp) },
      text = {
        Text("This permanently deletes the project and all its files from device storage.", color = tokens.fgMuted, fontSize = 13.sp)
      },
      confirmButton = {
        TextButton(onClick = { val id = meta.id; deleteTarget = null; onDeleteProject(id) }) {
          Text("Delete", color = tokens.error, fontWeight = FontWeight.SemiBold)
        }
      },
      dismissButton = {
        TextButton(onClick = { deleteTarget = null }) { Text("Cancel", color = tokens.fgMuted) }
      },
    )
  }

  timestampTooltipTarget?.let { meta ->
    AlertDialog(
      onDismissRequest = { timestampTooltipTarget = null },
      containerColor = tokens.bgSidebar,
      title = { Text(meta.name, color = tokens.fgActive, fontSize = 16.sp) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Created: ${formatExactTime(meta.createdAt)}", color = tokens.fg, fontSize = 12.sp)
          Text("Last opened: ${formatExactTime(meta.lastOpenedAt)}", color = tokens.fgMuted, fontSize = 12.sp)
          Text("Branch: ${meta.gitBranch}", color = tokens.accent, fontSize = 12.sp)
        }
      },
      confirmButton = {
        TextButton(onClick = { timestampTooltipTarget = null }) { Text("OK", color = tokens.accent) }
      },
    )
  }

  if (linkedFolderInfoOpen) {
    AlertDialog(
      onDismissRequest = { linkedFolderInfoOpen = false },
      containerColor = tokens.bgSidebar,
      title = { Text("Linked Folder Limitations", color = tokens.fgActive, fontSize = 16.sp) },
      text = {
        Text(
          "Android shared storage does not support POSIX symlinks or executable permissions. TitanCode redirects node_modules, .venv, target, build, dist, and .cache into fast private overlay folders automatically. For best performance, use Import Folder (SAF).",
          color = tokens.fgMuted,
          fontSize = 12.sp,
        )
      },
      confirmButton = {
        TextButton(onClick = { linkedFolderInfoOpen = false }) { Text("Got it", color = tokens.accent) }
      },
    )
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectCard(
  summary: ProjectSummary,
  onOpen: () -> Unit,
  onOpenTerminal: () -> Unit,
  onShowLinkedInfo: () -> Unit,
  onRename: () -> Unit,
  onDuplicate: () -> Unit,
  onExportZip: () -> Unit,
  onChangeIconColor: () -> Unit,
  onDelete: () -> Unit,
  onShowTimestampDetail: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  val meta = summary.meta
  val accentColor = Color(meta.colorHex)
  var menuOpen by remember(meta.id) { mutableStateOf(false) }

  Column(
    modifier = modifier
      .clip(RoundedCornerShape(8.dp))
      .background(tokens.bgSidebar)
      .border(1.dp, tokens.border, RoundedCornerShape(8.dp))
      .combinedClickable(
        onClick = onOpen,
        onLongClick = { menuOpen = true },
      )
      .padding(12.dp)
      .testTag("project_card_${meta.name}"),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
        Box(
          modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(accentColor.copy(alpha = 0.20f))
            .border(1.dp, accentColor.copy(alpha = 0.6f), RoundedCornerShape(8.dp)),
          contentAlignment = Alignment.Center,
        ) {
          Text(meta.iconEmoji, fontSize = 17.sp)
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = meta.name,
            color = tokens.fgActive,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${summary.fileCount} file(s) · ${FileTypeCatalog.formatSize(summary.totalSizeBytes)}",
            color = tokens.fgMuted,
            fontSize = 11.sp,
          )
        }
      }

      Box {
        IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("project_menu_${meta.name}")) {
          Icon(Icons.Filled.MoreVert, contentDescription = "Project options", tint = tokens.fgMuted, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(
          expanded = menuOpen,
          onDismissRequest = { menuOpen = false },
          modifier = Modifier.background(tokens.bgSidebar),
        ) {
          DropdownMenuItem(
            leadingIcon = { Icon(Icons.Filled.FolderOpen, null, tint = tokens.accent, modifier = Modifier.size(16.dp)) },
            text = { Text("Open", color = tokens.fg) },
            onClick = { menuOpen = false; onOpen() },
          )
          DropdownMenuItem(
            text = { Text("Open terminal here", color = tokens.fg) },
            onClick = { menuOpen = false; onOpenTerminal() },
          )
          DropdownMenuItem(
            leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null, tint = tokens.fgMuted, modifier = Modifier.size(16.dp)) },
            text = { Text("Rename", color = tokens.fg) },
            onClick = { menuOpen = false; onRename() },
          )
          DropdownMenuItem(
            leadingIcon = { Icon(Icons.Filled.ContentCopy, null, tint = tokens.fgMuted, modifier = Modifier.size(16.dp)) },
            text = { Text("Duplicate", color = tokens.fg) },
            onClick = { menuOpen = false; onDuplicate() },
          )
          DropdownMenuItem(
            leadingIcon = { Icon(Icons.Filled.Archive, null, tint = tokens.fgMuted, modifier = Modifier.size(16.dp)) },
            text = { Text("Export ZIP", color = tokens.fg) },
            onClick = { menuOpen = false; onExportZip() },
          )
          DropdownMenuItem(
            leadingIcon = { Icon(Icons.Filled.Palette, null, tint = tokens.fgMuted, modifier = Modifier.size(16.dp)) },
            text = { Text("Change icon & color", color = tokens.fg) },
            onClick = { menuOpen = false; onChangeIconColor() },
          )
          DropdownMenuItem(
            leadingIcon = { Icon(Icons.Filled.Delete, null, tint = tokens.error, modifier = Modifier.size(16.dp)) },
            text = { Text("Delete", color = tokens.error) },
            onClick = { menuOpen = false; onDelete() },
          )
        }
      }
    }

    if (summary.topLanguages.isNotEmpty()) {
      Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        summary.topLanguages.forEach { badge ->
          Box(
            modifier = Modifier
              .clip(RoundedCornerShape(3.dp))
              .background(tokens.bgInput)
              .padding(horizontal = 6.dp, vertical = 2.dp),
          ) {
            Text(badge, color = tokens.tokFunction, fontSize = 9.sp, fontWeight = FontWeight.Bold)
          }
        }
      }
    }

    if (meta.isLinkedFolder) {
      Text(
        text = "Linked folder · limited filesystem (What's this?)",
        color = tokens.warning,
        fontSize = 10.sp,
        modifier = Modifier.clickable(onClick = onShowLinkedInfo),
      )
    }

    HorizontalDivider(color = tokens.border.copy(alpha = 0.6f), thickness = 1.dp)

    Column(
      modifier = Modifier
        .fillMaxWidth()
        .clickable(onClick = onShowTimestampDetail),
    ) {
      Text(
        text = "Created: ${formatCreatedShort(meta.createdAt)}",
        color = tokens.fgMuted,
        fontSize = 10.sp,
      )
      Text(
        text = "Opened: ${formatRelativeTime(meta.lastOpenedAt)}",
        color = tokens.fg,
        fontSize = 10.sp,
      )
    }
  }
}

@Composable
private fun NewProjectDialog(
  existingNames: List<String>,
  onDismiss: () -> Unit,
  onCreateBlankOrTemplate: (name: String, template: ProjectTemplate, emoji: String, colorHex: Long) -> Unit,
  onPickFolder: () -> Unit,
  onPickZip: () -> Unit,
  onCloneGit: (url: String, customName: String?) -> Unit,
) {
  val tokens = TitanTheme.tokens
  var mode by remember { mutableStateOf("TEMPLATE") } // TEMPLATE, ZIP, GIT
  var selectedTemplate by remember { mutableStateOf(ProjectTemplate.BLANK) }
  var projectName by remember { mutableStateOf(NameValidator.suggestUniqueProjectName("my-project", existingNames)) }
  var selectedEmoji by remember { mutableStateOf("⚡") }
  var selectedColor by remember { mutableStateOf(0xFF007ACC) }
  var gitUrl by remember { mutableStateOf("") }

  val validation = remember(projectName, existingNames) {
    NameValidator.validateProjectName(projectName, existingNames)
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = tokens.bgSidebar,
    title = { Text("＋ New Project", color = tokens.fgActive, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("TEMPLATE" to "Create", "FOLDER" to "Folder", "ZIP" to "ZIP", "GIT" to "Git").forEach { (id, label) ->
            val active = mode == id
            Box(
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(4.dp))
                .background(if (active) tokens.accent else tokens.bgInput)
                .clickable { mode = id }
                .padding(vertical = 8.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(label, color = if (active) tokens.fgStatusBar else tokens.fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
          }
        }

        when (mode) {
          "TEMPLATE" -> {
            OutlinedTextField(
              value = projectName,
              onValueChange = { projectName = it },
              label = { Text("Project Name", fontSize = 12.sp) },
              singleLine = true,
              isError = validation is ValidationResult.Invalid,
            )
            if (validation is ValidationResult.Invalid) {
              Text(validation.reason, color = tokens.error, fontSize = 11.sp)
              validation.suggestion?.let { sug ->
                Box(
                  modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(tokens.accent.copy(alpha = 0.16f))
                    .border(1.dp, tokens.accent, RoundedCornerShape(4.dp))
                    .clickable { projectName = sug }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                  Text("Use $sug", color = tokens.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
              }
            }

            Text("Choose starting point:", color = tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            ProjectTemplate.entries.forEach { tpl ->
              val sel = selectedTemplate == tpl
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(6.dp))
                  .background(if (sel) tokens.bgSelection.copy(alpha = 0.45f) else tokens.bgInput)
                  .border(1.dp, if (sel) tokens.accent else tokens.border, RoundedCornerShape(6.dp))
                  .clickable {
                    selectedTemplate = tpl
                    selectedEmoji = tpl.emoji
                  }
                  .padding(10.dp)
                  .testTag("template_${tpl.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Text(tpl.emoji, fontSize = 18.sp)
                Column(modifier = Modifier.weight(1f)) {
                  Text(tpl.label, color = tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                  Text(tpl.description, color = tokens.fgMuted, fontSize = 10.sp)
                }
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
              projectEmojiChoices.forEach { em ->
                Box(
                  modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selectedEmoji == em) tokens.accent.copy(alpha = 0.25f) else tokens.bgInput)
                    .clickable { selectedEmoji = em },
                  contentAlignment = Alignment.Center,
                ) { Text(em, fontSize = 15.sp) }
              }
            }
          }
          "FOLDER" -> {
            Text(
              text = "Import any phone folder via Android's Storage Access Framework (recommended for full POSIX symlinks, chmod, and fast npm/pip performance). Heavy folders like node_modules and .venv are skipped automatically.",
              color = tokens.fgMuted,
              fontSize = 12.sp,
            )
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(6.dp))
                .background(tokens.accent)
                .clickable(onClick = onPickFolder)
                .padding(vertical = 12.dp)
                .testTag("new_project_pick_folder"),
              contentAlignment = Alignment.Center,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.FolderOpen, null, tint = tokens.fgStatusBar, modifier = Modifier.size(18.dp))
                Text("Select phone folder (SAF)", color = tokens.fgStatusBar, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
              }
            }
          }
          "ZIP" -> {
            Text(
              text = "Import any .zip archive (max 100 MB). Single wrapper folders are automatically unwrapped and unsafe ../ paths are blocked.",
              color = tokens.fgMuted,
              fontSize = 12.sp,
            )
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(6.dp))
                .background(tokens.accent)
                .clickable(onClick = onPickZip)
                .padding(vertical = 12.dp)
                .testTag("new_project_pick_zip"),
              contentAlignment = Alignment.Center,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Unarchive, null, tint = tokens.fgStatusBar, modifier = Modifier.size(18.dp))
                Text("Select .zip file", color = tokens.fgStatusBar, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
              }
            }
          }
          "GIT" -> {
            OutlinedTextField(
              value = gitUrl,
              onValueChange = { gitUrl = it },
              label = { Text("HTTPS Git Repo URL", fontSize = 12.sp) },
              placeholder = { Text("https://github.com/user/repo", fontSize = 12.sp) },
              singleLine = true,
            )
            Text("Downloads public main/master archive directly into a new project.", color = tokens.fgMuted, fontSize = 11.sp)
          }
        }
      }
    },
    confirmButton = {
      if (mode == "TEMPLATE") {
        TextButton(
          enabled = validation is ValidationResult.Valid,
          onClick = { onCreateBlankOrTemplate(projectName.trim(), selectedTemplate, selectedEmoji, selectedColor) },
        ) {
          Text("Create", color = if (validation is ValidationResult.Valid) tokens.accent else tokens.fgMuted, fontWeight = FontWeight.SemiBold)
        }
      } else if (mode == "GIT") {
        TextButton(
          enabled = gitUrl.isNotBlank(),
          onClick = { onCloneGit(gitUrl.trim(), null) },
        ) {
          Text("Clone", color = if (gitUrl.isNotBlank()) tokens.accent else tokens.fgMuted, fontWeight = FontWeight.SemiBold)
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel", color = tokens.fgMuted) }
    },
  )
}

@Composable
private fun ProjectRenameDialog(
  meta: ProjectMeta,
  existingNames: List<String>,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  val tokens = TitanTheme.tokens
  var value by remember(meta.id) { mutableStateOf(meta.name) }
  val validation = remember(value, existingNames, meta.name) {
    NameValidator.validateProjectName(value, existingNames, ignoreCurrentName = meta.name)
  }
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = tokens.bgSidebar,
    title = { Text("Rename Project", color = tokens.fgActive, fontSize = 16.sp) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = value,
          onValueChange = { value = it },
          singleLine = true,
          isError = validation is ValidationResult.Invalid,
        )
        if (validation is ValidationResult.Invalid) {
          Text(validation.reason, color = tokens.error, fontSize = 11.sp)
          validation.suggestion?.let { sug ->
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(tokens.accent.copy(alpha = 0.16f))
                .border(1.dp, tokens.accent, RoundedCornerShape(4.dp))
                .clickable { value = sug }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
              Text("Use $sug", color = tokens.accent, fontSize = 11.sp)
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(enabled = validation is ValidationResult.Valid, onClick = { onConfirm(value.trim()) }) {
        Text("Rename", color = if (validation is ValidationResult.Valid) tokens.accent else tokens.fgMuted)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel", color = tokens.fgMuted) }
    },
  )
}

@Composable
private fun ProjectIconColorDialog(
  meta: ProjectMeta,
  onDismiss: () -> Unit,
  onConfirm: (String, Long) -> Unit,
) {
  val tokens = TitanTheme.tokens
  var emoji by remember(meta.id) { mutableStateOf(meta.iconEmoji) }
  var color by remember(meta.id) { mutableStateOf(meta.colorHex) }
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = tokens.bgSidebar,
    title = { Text("Customize Project", color = tokens.fgActive, fontSize = 16.sp) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Icon", color = tokens.fgMuted, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
          projectEmojiChoices.forEach { em ->
            Box(
              modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (emoji == em) tokens.accent.copy(alpha = 0.25f) else tokens.bgInput)
                .clickable { emoji = em },
              contentAlignment = Alignment.Center,
            ) { Text(em, fontSize = 16.sp) }
          }
        }
        Text("Accent Color", color = tokens.fgMuted, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          projectColorChoices.forEach { hex ->
            Box(
              modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(hex))
                .border(2.dp, if (color == hex) Color.White else Color.Transparent, CircleShape)
                .clickable { color = hex },
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = { onConfirm(emoji, color) }) { Text("Save", color = tokens.accent) }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel", color = tokens.fgMuted) }
    },
  )
}

private fun formatCreatedShort(ms: Long): String =
  SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.getDefault()).format(Date(ms))

private fun formatExactTime(ms: Long): String =
  SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ms))

private fun formatRelativeTime(ms: Long): String {
  val diff = (System.currentTimeMillis() - ms).coerceAtLeast(0L)
  val mins = diff / 60_000L
  return when {
    mins < 1 -> "just now"
    mins < 60 -> "${mins}m ago"
    mins < 1440 -> "${mins / 60}h ago"
    else -> "${mins / 1440}d ago"
  }
}
