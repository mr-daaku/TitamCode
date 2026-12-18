package com.example.explorer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.editor.LanguageBadge
import com.example.fs.FsNode
import com.example.ui.theme.TitanTheme

@Composable
fun ExplorerSidebarView(
  nodes: List<FsNode>,
  activeFilePath: String?,
  onOpenFile: (String) -> Unit,
  onCreateFile: (parentDir: String, name: String) -> Unit,
  onCreateFolder: (parentDir: String, name: String) -> Unit,
  onRename: (path: String, newName: String) -> Unit,
  onDuplicate: (path: String) -> Unit,
  onDelete: (path: String) -> Unit,
  onMove: (sourcePath: String, targetFolder: String) -> Unit,
  onImportZip: () -> Unit,
  onExportZip: () -> Unit,
  onOpenDeviceFolder: () -> Unit,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  var collapsedDirs by remember { mutableStateOf(setOf<String>()) }
  var createDialogMode by remember { mutableStateOf<Pair<Boolean, String>?>(null) } // isFolder to parentPath
  var renameTarget by remember { mutableStateOf<FsNode?>(null) }
  var moveTarget by remember { mutableStateOf<FsNode?>(null) }

  val visibleNodes = remember(nodes, collapsedDirs) {
    nodes.filter { node ->
      val parts = node.path.split('/')
      var prefix = ""
      var hidden = false
      for (i in 0 until parts.lastIndex) {
        prefix = if (prefix.isEmpty()) parts[i] else "$prefix/${parts[i]}"
        if (prefix in collapsedDirs) {
          hidden = true
          break
        }
      }
      !hidden
    }
  }

  Column(modifier = modifier.fillMaxSize().background(tokens.bgSidebar)) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = "EXPLORER",
        color = tokens.fgMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
      )
      Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { createDialogMode = false to "" }, modifier = Modifier.testTag("explorer_new_file")) {
          Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = "New File", tint = tokens.fg, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = { createDialogMode = true to "" }, modifier = Modifier.testTag("explorer_new_folder")) {
          Icon(Icons.Filled.CreateNewFolder, contentDescription = "New Folder", tint = tokens.fg, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onRefresh, modifier = Modifier.testTag("explorer_refresh")) {
          Icon(Icons.Filled.Refresh, contentDescription = "Refresh explorer", tint = tokens.fg, modifier = Modifier.size(18.dp))
        }
      }
    }

    // Workspace Storage Actions (Import ZIP, Export ZIP, Open Device Folder)
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 8.dp, vertical = 2.dp),
      horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
      IconButton(onClick = onOpenDeviceFolder, modifier = Modifier.testTag("explorer_open_device_folder")) {
        Icon(Icons.Filled.FolderOpen, contentDescription = "Open device folder", tint = tokens.accent, modifier = Modifier.size(18.dp))
      }
      IconButton(onClick = onImportZip, modifier = Modifier.testTag("explorer_import_zip")) {
        Icon(Icons.Filled.Unarchive, contentDescription = "Import ZIP", tint = tokens.fg, modifier = Modifier.size(18.dp))
      }
      IconButton(onClick = onExportZip, modifier = Modifier.testTag("explorer_export_zip")) {
        Icon(Icons.Filled.Archive, contentDescription = "Export ZIP", tint = tokens.fg, modifier = Modifier.size(18.dp))
      }
    }

    HorizontalDivider(color = tokens.border, thickness = 1.dp)

    if (visibleNodes.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text("Workspace is empty. Tap + to create a file.", color = tokens.fgMuted, fontSize = 13.sp)
      }
    } else {
      LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(visibleNodes, key = { it.path }) { node ->
          val isSelected = node.path == activeFilePath
          val isCollapsed = node.path in collapsedDirs
          var menuOpen by remember(node.path) { mutableStateOf(false) }

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .background(if (isSelected) tokens.bgSelection.copy(alpha = 0.45f) else tokens.bgSidebar)
              .clickable {
                if (node.isDirectory) {
                  collapsedDirs = if (isCollapsed) collapsedDirs - node.path else collapsedDirs + node.path
                } else {
                  onOpenFile(node.path)
                }
              }
              .padding(start = (10 + node.depth * 14).dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
              .testTag("explorer_node_${node.name}"),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            if (node.isDirectory) {
              Icon(
                imageVector = if (isCollapsed) Icons.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = tokens.fgMuted,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(4.dp))
              Icon(
                imageVector = if (isCollapsed) Icons.Filled.Folder else Icons.Filled.FolderOpen,
                contentDescription = "Folder",
                tint = tokens.warning,
                modifier = Modifier.size(16.dp),
              )
            } else {
              Spacer(modifier = Modifier.width(12.dp))
              LanguageBadge(node.language, tokens)
            }

            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = node.name,
              color = if (isSelected) tokens.fgActive else tokens.fg,
              fontSize = 13.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )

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
                    onClick = {
                      menuOpen = false
                      createDialogMode = false to node.path
                    },
                  )
                  DropdownMenuItem(
                    text = { Text("New Folder Here", color = tokens.fg) },
                    onClick = {
                      menuOpen = false
                      createDialogMode = true to node.path
                    },
                  )
                }
                DropdownMenuItem(
                  text = { Text("Rename", color = tokens.fg) },
                  onClick = {
                    menuOpen = false
                    renameTarget = node
                  },
                )
                DropdownMenuItem(
                  text = { Text("Duplicate", color = tokens.fg) },
                  onClick = {
                    menuOpen = false
                    onDuplicate(node.path)
                  },
                )
                DropdownMenuItem(
                  text = { Text("Move to Folder", color = tokens.fg) },
                  onClick = {
                    menuOpen = false
                    moveTarget = node
                  },
                )
                DropdownMenuItem(
                  text = { Text("Delete", color = tokens.error) },
                  onClick = {
                    menuOpen = false
                    onDelete(node.path)
                  },
                )
              }
            }
          }
        }
      }
    }
  }

  createDialogMode?.let { (isFolder, parentPath) ->
    NameInputDialog(
      title = if (isFolder) "New Folder" else "New File",
      initialValue = if (isFolder) "utils" else "untitled.js",
      onDismiss = { createDialogMode = null },
      onConfirm = { name ->
        createDialogMode = null
        if (isFolder) onCreateFolder(parentPath, name) else onCreateFile(parentPath, name)
      },
    )
  }

  renameTarget?.let { node ->
    NameInputDialog(
      title = "Rename ${node.name}",
      initialValue = node.name,
      onDismiss = { renameTarget = null },
      onConfirm = { newName ->
        renameTarget = null
        onRename(node.path, newName)
      },
    )
  }

  moveTarget?.let { node ->
    val folders = listOf("") + nodes.filter { it.isDirectory && it.path != node.path }.map { it.path }
    AlertDialog(
      onDismissRequest = { moveTarget = null },
      containerColor = tokens.bgSidebar,
      title = { Text("Move ${node.name}", color = tokens.fgActive, fontSize = 16.sp) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          folders.forEach { dir ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  moveTarget = null
                  onMove(node.path, dir)
                }
                .padding(vertical = 10.dp, horizontal = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(Icons.Filled.Folder, contentDescription = null, tint = tokens.warning, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text(dir.ifBlank { "/ (workspace root)" }, color = tokens.fg, fontSize = 13.sp)
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { moveTarget = null }) { Text("Cancel", color = tokens.fgMuted) }
      },
    )
  }
}

@Composable
private fun NameInputDialog(
  title: String,
  initialValue: String,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  val tokens = TitanTheme.tokens
  var value by remember(initialValue) { mutableStateOf(initialValue) }
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = tokens.bgSidebar,
    title = { Text(title, color = tokens.fgActive, fontSize = 16.sp) },
    text = {
      OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        singleLine = true,
        shape = RoundedCornerShape(4.dp),
      )
    },
    confirmButton = {
      TextButton(
        onClick = { if (value.isNotBlank()) onConfirm(value.trim()) },
      ) {
        Text("Confirm", color = tokens.accent)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel", color = tokens.fgMuted)
      }
    },
  )
}
