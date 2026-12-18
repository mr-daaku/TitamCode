package com.example.palette

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.editor.DocumentSymbol
import com.example.editor.LanguageBadge
import com.example.fs.FsNode
import com.example.ui.theme.TitanTheme

data class PaletteCommand(
  val id: String,
  val title: String,
  val subtitle: String,
  val shortcut: String = "",
  val action: () -> Unit,
)

sealed interface PaletteItem {
  data class FileEntry(val node: FsNode) : PaletteItem
  data class CommandEntry(val cmd: PaletteCommand) : PaletteItem
  data class SymbolEntry(val symbol: DocumentSymbol) : PaletteItem
}

@Composable
fun CommandPaletteOverlay(
  initialQuery: String,
  files: List<FsNode>,
  symbols: List<DocumentSymbol>,
  commands: List<PaletteCommand>,
  onOpenFile: (String) -> Unit,
  onJumpToLine: (Int) -> Unit,
  onDismiss: () -> Unit,
) {
  val tokens = TitanTheme.tokens
  var query by remember(initialQuery) { mutableStateOf(initialQuery) }

  val filteredItems = remember(query, files, symbols, commands) {
    when {
      query.startsWith(">") -> {
        val term = query.removePrefix(">").trim()
        commands
          .filter { fuzzyMatch(it.title, term) || fuzzyMatch(it.subtitle, term) }
          .map { PaletteItem.CommandEntry(it) }
      }
      query.startsWith("@") -> {
        val term = query.removePrefix("@").trim()
        symbols
          .filter { fuzzyMatch(it.name, term) }
          .map { PaletteItem.SymbolEntry(it) }
      }
      else -> {
        val term = query.trim()
        val matchedFiles = files
          .filter { !it.isDirectory && (term.isEmpty() || fuzzyMatch(it.path, term)) }
          .take(30)
          .map { PaletteItem.FileEntry(it) }
        val matchedCmds = if (term.isNotEmpty()) {
          commands
            .filter { fuzzyMatch(it.title, term) }
            .take(8)
            .map { PaletteItem.CommandEntry(it) }
        } else emptyList()
        matchedFiles + matchedCmds
      }
    }
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(top = 48.dp, start = 16.dp, end = 16.dp),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(8.dp))
          .background(tokens.bgSidebar)
          .border(1.dp, tokens.border, RoundedCornerShape(8.dp)),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .background(tokens.bgInput)
            .padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
              Text(
                "Type file name, '>' for commands, '@' for symbols...",
                color = tokens.fgMuted,
                fontSize = 13.sp,
              )
            }
            BasicTextField(
              value = query,
              onValueChange = { query = it },
              singleLine = true,
              cursorBrush = SolidColor(tokens.accent),
              textStyle = TextStyle(color = tokens.fgActive, fontSize = 14.sp),
              modifier = Modifier.fillMaxWidth().testTag("command_palette_input"),
            )
          }
          IconButton(onClick = onDismiss) {
            Icon(Icons.Filled.Close, contentDescription = "Close palette", tint = tokens.fgMuted, modifier = Modifier.size(18.dp))
          }
        }

        // Quick mode chips
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ModeChip("Files", !query.startsWith(">") && !query.startsWith("@")) { query = "" }
          ModeChip("> Commands", query.startsWith(">")) { query = ">" }
          ModeChip("@ Symbols", query.startsWith("@")) { query = "@" }
        }

        HorizontalDivider(color = tokens.border, thickness = 1.dp)

        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
          if (filteredItems.isEmpty()) {
            item {
              Text(
                "No matching items",
                color = tokens.fgMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(16.dp),
              )
            }
          } else {
            items(filteredItems) { item ->
              when (item) {
                is PaletteItem.FileEntry -> {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .clickable {
                        onDismiss()
                        onOpenFile(item.node.path)
                      }
                      .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    LanguageBadge(item.node.language, tokens)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(item.node.name, color = tokens.fgActive, fontSize = 13.sp)
                      Text(item.node.path, color = tokens.fgMuted, fontSize = 11.sp)
                    }
                  }
                }
                is PaletteItem.CommandEntry -> {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .clickable {
                        onDismiss()
                        item.cmd.action()
                      }
                      .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Icon(Icons.Filled.Terminal, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(item.cmd.title, color = tokens.fgActive, fontSize = 13.sp)
                      Text(item.cmd.subtitle, color = tokens.fgMuted, fontSize = 11.sp)
                    }
                    if (item.cmd.shortcut.isNotEmpty()) {
                      Text(item.cmd.shortcut, color = tokens.fgMuted, fontSize = 11.sp)
                    }
                  }
                }
                is PaletteItem.SymbolEntry -> {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .clickable {
                        onDismiss()
                        onJumpToLine(item.symbol.line)
                      }
                      .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(item.symbol.kind, color = tokens.tokFunction, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(42.dp))
                    Text(item.symbol.name, color = tokens.fgActive, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text("Ln ${item.symbol.line}", color = tokens.fgMuted, fontSize = 11.sp)
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ModeChip(label: String, active: Boolean, onClick: () -> Unit) {
  val tokens = TitanTheme.tokens
  Box(
    modifier = Modifier
      .clip(RoundedCornerShape(4.dp))
      .background(if (active) tokens.accent.copy(alpha = 0.25f) else tokens.bgInput)
      .border(1.dp, if (active) tokens.accent else tokens.border, RoundedCornerShape(4.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 6.dp),
  ) {
    Text(label, color = if (active) tokens.fgActive else tokens.fgMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
  }
}

@Composable
fun GoToLineDialog(
  maxLine: Int,
  onDismiss: () -> Unit,
  onGoToLine: (Int) -> Unit,
) {
  val tokens = TitanTheme.tokens
  var input by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = tokens.bgSidebar,
    title = { Text("Go to Line (1–$maxLine)", color = tokens.fgActive, fontSize = 16.sp) },
    text = {
      OutlinedTextField(
        value = input,
        onValueChange = { s -> input = s.filter { it.isDigit() } },
        singleLine = true,
        placeholder = { Text("Enter line number") },
      )
    },
    confirmButton = {
      TextButton(
        onClick = {
          val line = input.toIntOrNull()?.coerceIn(1, maxLine.coerceAtLeast(1)) ?: 1
          onGoToLine(line)
        },
      ) {
        Text("Go", color = tokens.accent)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel", color = tokens.fgMuted) }
    },
  )
}

private fun fuzzyMatch(haystack: String, needle: String): Boolean {
  if (needle.isEmpty()) return true
  val h = haystack.lowercase()
  val n = needle.lowercase()
  if (h.contains(n)) return true
  var ni = 0
  for (ch in h) {
    if (ch == n[ni]) {
      ni++
      if (ni == n.length) return true
    }
  }
  return false
}
