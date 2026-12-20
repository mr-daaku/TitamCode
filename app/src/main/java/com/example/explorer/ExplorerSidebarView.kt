package com.example.explorer

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.editor.DocumentSymbol
import com.example.editor.FileIconBadge
import com.example.fs.ConflictResolution
import com.example.fs.FileTypeCatalog
import com.example.fs.FsNode
import com.example.fs.NameValidator
import com.example.fs.ValidationResult
import com.example.ui.theme.TitanTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TreeClipboardItem(
  val path: String,
  val isCut: Boolean,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExplorerSidebarView(
  projectName: String,
  nodes: List<FsNode>,
  activeFilePath: String?,
  expandedDirs: Set<String>,
  expandedOutlineFiles: Set<String>,
  fileOutlines: Map<String, List<DocumentSymbol>>,
  clipboardItem: TreeClipboardItem?,
  onToggleDirExpanded: (String) -> Unit,
  onExpandAll: () -> Unit,
  onCollapseAll: () -> Unit,
  onExpandSubtree: (String, Boolean) -> Unit,
  onToggleFileOutline: (String) -> Unit,
  onOpenFile: (String, Int?) -> Unit,
  onCreateFile: (parentDir: String, name: String) -> Unit,
  onCreateFolder: (parentDir: String, name: String) -> Unit,
  onRename: (path: String, newName: String) -> Unit,
  onDuplicate: (path: String) -> Unit,
  onDelete: (path: String) -> Unit,
  onCopyOrCut: (path: String, isCut: Boolean) -> Unit,
  onPasteInto: (targetFolder: String, resolution: ConflictResolution) -> Unit,
  onMove: (sourcePath: String, targetFolder: String, resolution: ConflictResolution) -> Unit,
  onImportZip: () -> Unit,
  onExportZip: () -> Unit,
  onOpenDeviceFolder: () -> Unit,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  var filterQuery by remember { mutableStateOf("") }
  var createDialogMode by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
  var renameTarget by remember { mutableStateOf<FsNode?>(null) }
  var moveTarget by remember { mutableStateOf<FsNode?>(null) }
  var deleteTarget by remember { mutableStateOf<FsNode?>(null) }
  var infoTarget by remember { mutableStateOf<FsNode?>(null) }

  val visibleNodes = remember(nodes, expandedDirs, filterQuery) {
    val q = filterQuery.trim().lowercase()
    if (q.isNotEmpty()) {
      nodes.filter { it.name.lowercase().contains(q) || it.path.lowercase().contains(q) }
    } else {
      nodes.filter { node ->
        val parts = node.path.split('/')
        var prefix = ""
        var visible = true
        for (i in 0 until parts.lastIndex) {
          prefix = if (prefix.isEmpty()) parts[i] else "$prefix/${parts[i]}"
          if (prefix !in expandedDirs) {
            visible = false
            break
          }
        }
        visible
      }
    }
  }

  val siblingsByParent = remember(nodes) {
    nodes.groupBy { node ->
      if ('/' in node.path) node.path.substringBeforeLast('/') else ""
    }.mapValues { entry -> entry.value.map { it.name } }
  }

  val caseCollisionPaths = remember(nodes) {
    val colliding = mutableSetOf<String>()
    nodes.groupBy { node ->
      if ('/' in node.path) node.path.substringBeforeLast('/') else ""
    }.values.forEach { siblings ->
      siblings.groupBy { it.name.lowercase() }.values
        .filter { it.size > 1 }
        .forEach { group -> group.forEach { colliding.add(it.path) } }
    }
    colliding
  }

  Column(modifier = modifier.fillMaxSize().background(tokens.bgSidebar)) {
    // Explorer Header + Actions
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "EXPLORER",
          color = tokens.fgMuted,
          fontSize = 10.sp,
          fontWeight = FontWeight.SemiBold,
          letterSpacing = 0.8.sp,
        )
        Text(
          text = projectName,
          color = tokens.fgActive,
          fontSize = 12.sp,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { createDialogMode = false to "" }, modifier = Modifier.testTag("explorer_new_file")) {
          Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = "New File", tint = tokens.fg, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = { createDialogMode = true to "" }, modifier = Modifier.testTag("explorer_new_folder")) {
          Icon(Icons.Filled.CreateNewFolder, contentDescription = "New Folder", tint = tokens.fg, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onExpandAll, modifier = Modifier.testTag("explorer_expand_all")) {
          Icon(Icons.Filled.UnfoldMore, contentDescription = "Expand All", tint = tokens.fgMuted, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onCollapseAll, modifier = Modifier.testTag("explorer_collapse_all")) {
          Icon(Icons.Filled.UnfoldLess, contentDescription = "Collapse All", tint = tokens.fgMuted, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onRefresh, modifier = Modifier.testTag("explorer_refresh")) {
          Icon(Icons.Filled.Refresh, contentDescription = "Refresh explorer", tint = tokens.fgMuted, modifier = Modifier.size(17.dp))
        }
      }
    }

    // Filter Box
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 8.dp, vertical = 4.dp)
        .clip(RoundedCornerShape(4.dp))
        .background(tokens.bgInput)
        .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
        .padding(horizontal = 8.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(Icons.Filled.FilterList, contentDescription = null, tint = tokens.fgMuted, modifier = Modifier.size(14.dp))
      Box(modifier = Modifier.weight(1f)) {
        if (filterQuery.isEmpty()) Text("Filter files & folders…", color = tokens.fgMuted, fontSize = 11.sp)
        BasicTextField(
          value = filterQuery,
          onValueChange = { filterQuery = it },
          singleLine = true,
          cursorBrush = SolidColor(tokens.accent),
          textStyle = TextStyle(color = tokens.fg, fontSize = 12.sp),
          modifier = Modifier.fillMaxWidth().testTag("explorer_filter_input"),
        )
      }
      if (clipboardItem != null) {
        Text(
          text = "Paste",
          color = tokens.accent,
          fontSize = 11.sp,
          fontWeight = FontWeight.SemiBold,
          modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(tokens.accent.copy(alpha = 0.16f))
            .clickable { onPasteInto("", ConflictResolution.KEEP_BOTH) }
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .testTag("explorer_paste_root"),
        )
      }
    }

    // Workspace Storage Actions
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 8.dp),
      horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
      IconButton(onClick = onOpenDeviceFolder, modifier = Modifier.testTag("explorer_open_device_folder")) {
        Icon(Icons.Filled.FolderOpen, contentDescription = "Open device folder", tint = tokens.accent, modifier = Modifier.size(18.dp))
      }
      IconButton(onClick = onImportZip, modifier = Modifier.testTag("explorer_import_zip")) {
        Icon(Icons.Filled.Unarchive, contentDescription = "Import ZIP into project", tint = tokens.fg, modifier = Modifier.size(18.dp))
      }
      IconButton(onClick = onExportZip, modifier = Modifier.testTag("explorer_export_zip")) {
        Icon(Icons.Filled.Archive, contentDescription = "Export project ZIP", tint = tokens.fg, modifier = Modifier.size(18.dp))
      }
    }

    HorizontalDivider(color = tokens.border, thickness = 1.dp)

    if (visibleNodes.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = if (nodes.isEmpty()) "This project has 0 files." else "No matching files.",
            color = tokens.fgMuted,
            fontSize = 13.sp,
          )
          if (nodes.isEmpty()) {
            Text(
              text = "+ New File  |  + New Folder  |  Import ZIP",
              color = tokens.accent,
              fontSize = 12.sp,
              fontWeight = FontWeight.Medium,
              modifier = Modifier.clickable { createDialogMode = false to "" },
            )
          }
        }
      }
    } else {
      LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(visibleNodes, key = { it.path }) { node ->
          val isSelected = node.path == activeFilePath
          val isExpanded = node.path in expandedDirs
          val symbols = if (!node.isDirectory) fileOutlines[node.path].orEmpty() else emptyList()
          val outlineExpanded = node.path in expandedOutlineFiles
          var menuOpen by remember(node.path) { mutableStateOf(false) }

          Column {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .alpha(if (node.isGitIgnored) 0.55f else 1f)
                .background(if (isSelected) tokens.bgSelection.copy(alpha = 0.45f) else tokens.bgSidebar)
                .combinedClickable(
                  onClick = {
                    if (node.isDirectory) {
                      onToggleDirExpanded(node.path)
                    } else {
                      onOpenFile(node.path, null)
                    }
                  },
                  onLongClick = { menuOpen = true },
                )
                .padding(end = 4.dp)
                .testTag("explorer_node_${node.name}"),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              // Indent guides per nesting depth
              Row(modifier = Modifier.padding(start = 8.dp)) {
                repeat(node.depth) {
                  Box(
                    modifier = Modifier
                      .width(12.dp)
                      .fillMaxHeight()
                      .padding(start = 5.dp),
                  ) {
                    Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(tokens.border.copy(alpha = 0.5f)))
                  }
                }
              }

              if (node.isDirectory) {
                val (folderEmoji, folderColor) = remember(node.name) { FileTypeCatalog.folderBadge(node.name) }
                Icon(
                  imageVector = if (isExpanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowRight,
                  contentDescription = if (isExpanded) "Collapse ${node.name}" else "Expand ${node.name}",
                  tint = tokens.fgMuted,
                  modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable { onToggleDirExpanded(node.path) }
                    .padding(4.dp)
                    .size(16.dp),
                )
                Text(folderEmoji, fontSize = 13.sp)
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                  text = node.name,
                  color = if (isSelected) tokens.fgActive else folderColor,
                  fontSize = 13.sp,
                  fontWeight = FontWeight.Medium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
              } else {
                if (symbols.isNotEmpty()) {
                  Icon(
                    imageVector = if (outlineExpanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowRight,
                    contentDescription = "Toggle outline for ${node.name}",
                    tint = tokens.fgMuted,
                    modifier = Modifier
                      .clickable { onToggleFileOutline(node.path) }
                      .padding(4.dp)
                      .size(14.dp),
                  )
                } else {
                  Spacer(modifier = Modifier.width(18.dp))
                }
                FileIconBadge(node.name, tokens)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = node.name,
                  color = if (isSelected) tokens.fgActive else tokens.fg,
                  fontSize = 13.sp,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                Text(
                  text = FileTypeCatalog.formatSize(node.sizeBytes),
                  color = tokens.fgMuted,
                  fontSize = 10.sp,
                  modifier = Modifier.padding(end = 4.dp),
                )
              }

              if (node.path in caseCollisionPaths) {
                Text(
                  text = "⚠️",
                  fontSize = 11.sp,
                  modifier = Modifier
                    .clickable { renameTarget = node }
                    .padding(horizontal = 3.dp)
                    .testTag("explorer_collision_badge_${node.name}"),
                )
              }

              node.gitStatus?.let { status ->
                val statusColor = when (status) {
                  "M" -> tokens.gitModified
                  "A", "U" -> tokens.gitAdded
                  "D" -> tokens.gitDeleted
                  else -> tokens.fgMuted
                }
                Text(
                  text = status,
                  color = statusColor,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                  modifier = Modifier.padding(horizontal = 3.dp),
                )
              }

              Box {
                IconButton(onClick = { menuOpen = true }) {
                  Icon(Icons.Filled.MoreVert, contentDescription = "Actions for ${node.name}", tint = tokens.fgMuted, modifier = Modifier.size(16.dp))
                }
                DropdownMenu(
                  expanded = menuOpen,
                  onDismissRequest = { menuOpen = false },
                  modifier = Modifier.background(tokens.bgSidebar),
                ) {
                  if (node.isDirectory) {
                    DropdownMenuItem(
                      text = { Text("New File Here", color = tokens.fg) },
                      onClick = { menuOpen = false; createDialogMode = false to node.path },
                    )
                    DropdownMenuItem(
                      text = { Text("New Folder Here", color = tokens.fg) },
                      onClick = { menuOpen = false; createDialogMode = true to node.path },
                    )
                    DropdownMenuItem(
                      text = { Text("Expand All Inside", color = tokens.fg) },
                      onClick = { menuOpen = false; onExpandSubtree(node.path, true) },
                    )
                    DropdownMenuItem(
                      text = { Text("Collapse All Inside", color = tokens.fg) },
                      onClick = { menuOpen = false; onExpandSubtree(node.path, false) },
                    )
                    if (clipboardItem != null) {
                      DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Filled.ContentPaste, null, tint = tokens.accent, modifier = Modifier.size(16.dp)) },
                        text = { Text("Paste Here", color = tokens.accent) },
                        onClick = { menuOpen = false; onPasteInto(node.path, ConflictResolution.KEEP_BOTH) },
                      )
                    }
                  }
                  if (node.path in caseCollisionPaths) {
                    DropdownMenuItem(
                      text = { Text("⚠️ Fix name (case conflict)", color = tokens.warning) },
                      onClick = { menuOpen = false; renameTarget = node },
                    )
                  }
                  DropdownMenuItem(
                    text = { Text("Rename", color = tokens.fg) },
                    onClick = { menuOpen = false; renameTarget = node },
                  )
                  DropdownMenuItem(
                    text = { Text("Duplicate", color = tokens.fg) },
                    onClick = { menuOpen = false; onDuplicate(node.path) },
                  )
                  DropdownMenuItem(
                    leadingIcon = { Icon(Icons.Filled.ContentCopy, null, tint = tokens.fgMuted, modifier = Modifier.size(16.dp)) },
                    text = { Text("Copy", color = tokens.fg) },
                    onClick = { menuOpen = false; onCopyOrCut(node.path, false) },
                  )
                  DropdownMenuItem(
                    leadingIcon = { Icon(Icons.Filled.DriveFileMove, null, tint = tokens.fgMuted, modifier = Modifier.size(16.dp)) },
                    text = { Text("Cut / Move", color = tokens.fg) },
                    onClick = { menuOpen = false; moveTarget = node },
                  )
                  DropdownMenuItem(
                    leadingIcon = { Icon(Icons.Filled.Info, null, tint = tokens.fgMuted, modifier = Modifier.size(16.dp)) },
                    text = { Text("File Info", color = tokens.fg) },
                    onClick = { menuOpen = false; infoTarget = node },
                  )
                  DropdownMenuItem(
                    leadingIcon = { Icon(Icons.Filled.Delete, null, tint = tokens.error, modifier = Modifier.size(16.dp)) },
                    text = { Text("Delete", color = tokens.error) },
                    onClick = { menuOpen = false; deleteTarget = node },
                  )
                }
              }
            }

            // Inline File Outline Symbols (directly under expanded code files)
            if (!node.isDirectory && outlineExpanded && symbols.isNotEmpty()) {
              symbols.forEach { sym ->
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenFile(node.path, sym.line) }
                    .padding(start = (24 + (node.depth + 1) * 12).dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Text(
                    text = sym.kind,
                    color = tokens.tokFunction,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    text = sym.name,
                    color = tokens.fg,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  Text("L${sym.line}", color = tokens.fgMuted, fontSize = 10.sp)
                }
              }
            }
          }
        }
      }
    }
  }

  createDialogMode?.let { (isFolder, parentPath) ->
    val existing = siblingsByParent[parentPath].orEmpty()
    ValidatedNameDialog(
      title = if (isFolder) "New Folder" else "New File",
      initialValue = if (isFolder) "src" else "index.js",
      existingNames = existing,
      ignoreCurrentName = null,
      onDismiss = { createDialogMode = null },
      onConfirm = { name ->
        createDialogMode = null
        if (isFolder) onCreateFolder(parentPath, name) else onCreateFile(parentPath, name)
      },
    )
  }

  renameTarget?.let { node ->
    val parentPath = if ('/' in node.path) node.path.substringBeforeLast('/') else ""
    val existing = siblingsByParent[parentPath].orEmpty()
    ValidatedNameDialog(
      title = "Rename ${node.name}",
      initialValue = node.name,
      existingNames = existing,
      ignoreCurrentName = node.name,
      onDismiss = { renameTarget = null },
      onConfirm = { newName ->
        renameTarget = null
        onRename(node.path, newName)
      },
    )
  }

  moveTarget?.let { node ->
    val folders = listOf("") + nodes.filter { it.isDirectory && it.path != node.path }.map { it.path }
    var chosenConflictRes by remember { mutableStateOf(ConflictResolution.KEEP_BOTH) }
    AlertDialog(
      onDismissRequest = { moveTarget = null },
      containerColor = tokens.bgSidebar,
      title = { Text("Move ${node.name}", color = tokens.fgActive, fontSize = 16.sp) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("If name collides:", color = tokens.fgMuted, fontSize = 11.sp)
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ConflictResolution.entries.forEach { res ->
              val selected = chosenConflictRes == res
              Box(
                modifier = Modifier
                  .clip(RoundedCornerShape(4.dp))
                  .background(if (selected) tokens.accent else tokens.bgInput)
                  .clickable { chosenConflictRes = res }
                  .padding(horizontal = 8.dp, vertical = 4.dp),
              ) {
                Text(
                  text = res.name.lowercase().replace('_', ' '),
                  color = if (selected) tokens.fgStatusBar else tokens.fg,
                  fontSize = 10.sp,
                )
              }
            }
          }
          Spacer(modifier = Modifier.height(6.dp))
          folders.forEach { dir ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  moveTarget = null
                  onMove(node.path, dir, chosenConflictRes)
                }
                .padding(vertical = 8.dp, horizontal = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(Icons.Filled.Folder, contentDescription = null, tint = tokens.warning, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text(dir.ifBlank { "/ (project root)" }, color = tokens.fg, fontSize = 13.sp)
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { moveTarget = null }) { Text("Cancel", color = tokens.fgMuted) }
      },
    )
  }

  deleteTarget?.let { node ->
    AlertDialog(
      onDismissRequest = { deleteTarget = null },
      containerColor = tokens.bgSidebar,
      title = { Text("Delete ${node.name}?", color = tokens.fgActive, fontSize = 16.sp) },
      text = {
        Text(
          text = if (node.isDirectory) "This will permanently delete folder '${node.path}' and its contents."
          else "Permanently delete '${node.path}'?",
          color = tokens.fgMuted,
          fontSize = 13.sp,
        )
      },
      confirmButton = {
        TextButton(onClick = { val p = node.path; deleteTarget = null; onDelete(p) }) {
          Text("Delete", color = tokens.error, fontWeight = FontWeight.SemiBold)
        }
      },
      dismissButton = {
        TextButton(onClick = { deleteTarget = null }) { Text("Cancel", color = tokens.fgMuted) }
      },
    )
  }

  infoTarget?.let { node ->
    val fmtDate = remember(node.lastModified) {
      SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(node.lastModified))
    }
    AlertDialog(
      onDismissRequest = { infoTarget = null },
      containerColor = tokens.bgSidebar,
      title = { Text("File Info", color = tokens.fgActive, fontSize = 16.sp) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Name: ${node.name}", color = tokens.fg, fontSize = 12.sp)
          Text("Path: /${node.path}", color = tokens.fgMuted, fontSize = 12.sp)
          Text("Type: ${if (node.isDirectory) "Folder" else node.language.displayName}", color = tokens.fgMuted, fontSize = 12.sp)
          if (!node.isDirectory) {
            Text("Size: ${FileTypeCatalog.formatSize(node.sizeBytes)} (${node.sizeBytes} bytes)", color = tokens.fgMuted, fontSize = 12.sp)
          }
          Text("Modified: $fmtDate", color = tokens.fgMuted, fontSize = 12.sp)
          Text("Git status: ${node.gitStatus ?: "Clean"}", color = tokens.fgMuted, fontSize = 12.sp)
        }
      },
      confirmButton = {
        TextButton(onClick = { infoTarget = null }) { Text("Close", color = tokens.accent) }
      },
    )
  }
}

@Composable
private fun ValidatedNameDialog(
  title: String,
  initialValue: String,
  existingNames: List<String>,
  ignoreCurrentName: String?,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  val tokens = TitanTheme.tokens
  var value by remember(initialValue) { mutableStateOf(initialValue) }
  val validation = remember(value, existingNames, ignoreCurrentName) {
    NameValidator.validateUniqueEntryInFolder(value, existingNames, ignoreName = ignoreCurrentName)
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = tokens.bgSidebar,
    title = { Text(title, color = tokens.fgActive, fontSize = 16.sp) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = value,
          onValueChange = { value = it },
          singleLine = true,
          isError = validation is ValidationResult.Invalid,
          shape = RoundedCornerShape(4.dp),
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
              Text("Use \"$sug\"", color = tokens.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        enabled = validation is ValidationResult.Valid,
        onClick = { onConfirm(value.trim()) },
      ) {
        Text("Confirm", color = if (validation is ValidationResult.Valid) tokens.accent else tokens.fgMuted)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel", color = tokens.fgMuted)
      }
    },
  )
}
