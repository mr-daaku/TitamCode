package com.example.scm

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.TitanTheme
import com.example.workbench.LocalCommit
import com.example.workbench.ScmFileChange

@Composable
fun ScmSidebarView(
  branch: String,
  changes: List<ScmFileChange>,
  stagedPaths: Set<String>,
  commits: List<LocalCommit>,
  onToggleStage: (String) -> Unit,
  onStageAll: () -> Unit,
  onCommit: (String) -> Unit,
  onOpenFile: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  var commitMsg by remember { mutableStateOf("") }
  var diffTarget by remember { mutableStateOf<ScmFileChange?>(null) }

  Column(modifier = modifier.fillMaxSize().background(tokens.bgSidebar)) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "SOURCE CONTROL",
        color = tokens.fgMuted,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
      )
      Text(
        text = "branch: $branch",
        color = tokens.accent,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
      )
    }

    // Commit box
    Column(modifier = Modifier.padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(36.dp)
          .clip(RoundedCornerShape(4.dp))
          .background(tokens.bgInput)
          .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
          .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
      ) {
        if (commitMsg.isEmpty()) {
          Text("Commit message (local snapshot)", color = tokens.fgMuted, fontSize = 12.sp)
        }
        BasicTextField(
          value = commitMsg,
          onValueChange = { commitMsg = it },
          singleLine = true,
          cursorBrush = SolidColor(tokens.accent),
          textStyle = TextStyle(color = tokens.fg, fontSize = 12.sp),
          modifier = Modifier.fillMaxWidth().testTag("scm_commit_input"),
        )
      }

      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
          modifier = Modifier
            .weight(1f)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(4.dp))
            .background(if (commitMsg.isNotBlank() && changes.isNotEmpty()) tokens.accent else tokens.badge)
            .clickable(enabled = commitMsg.isNotBlank() && changes.isNotEmpty()) {
              onCommit(commitMsg)
              commitMsg = ""
            }
            .padding(vertical = 8.dp)
            .testTag("scm_commit_btn"),
          contentAlignment = Alignment.Center,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = tokens.fgStatusBar, modifier = Modifier.size(14.dp))
            Text("Commit", color = tokens.fgStatusBar, fontSize = 12.sp, fontWeight = FontWeight.Medium)
          }
        }
        Box(
          modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(4.dp))
            .background(tokens.bgInput)
            .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
            .clickable(enabled = changes.isNotEmpty(), onClick = onStageAll)
            .padding(horizontal = 10.dp, vertical = 8.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text("Stage All", color = tokens.fg, fontSize = 12.sp)
        }
      }
      Text(
        text = "Remote Git clone/push (isomorphic-git) arrives in v0.2.0.",
        color = tokens.fgMuted,
        fontSize = 10.sp,
      )
    }

    Spacer(modifier = Modifier.height(8.dp))
    HorizontalDivider(color = tokens.border, thickness = 1.dp)

    LazyColumn(modifier = Modifier.fillMaxSize()) {
      item {
        Text(
          text = "CHANGES (${changes.size})",
          color = tokens.fgMuted,
          fontSize = 11.sp,
          fontWeight = FontWeight.SemiBold,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
      }
      if (changes.isEmpty()) {
        item {
          Text(
            text = "Working tree clean.",
            color = tokens.fgMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
          )
        }
      } else {
        items(changes, key = { it.path }) { change ->
          val isStaged = change.path in stagedPaths
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clickable { onOpenFile(change.path) }
              .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = change.status,
              color = if (change.status == "A") tokens.gitAdded else tokens.gitModified,
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.width(18.dp),
            )
            Text(
              text = change.path,
              color = tokens.fg,
              fontSize = 12.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { diffTarget = change }) {
              Icon(Icons.Filled.Difference, contentDescription = "View inline diff", tint = tokens.fgMuted, modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = { onToggleStage(change.path) }) {
              Icon(
                imageVector = if (isStaged) Icons.Filled.Remove else Icons.Filled.Add,
                contentDescription = if (isStaged) "Unstage" else "Stage",
                tint = if (isStaged) tokens.gitAdded else tokens.fg,
                modifier = Modifier.size(16.dp),
              )
            }
          }
        }
      }

      if (commits.isNotEmpty()) {
        item {
          HorizontalDivider(color = tokens.border, thickness = 1.dp, modifier = Modifier.padding(vertical = 8.dp))
          Text(
            text = "COMMITS (${commits.size})",
            color = tokens.fgMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
          )
        }
        items(commits, key = { it.id }) { commit ->
          Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text("${commit.id} · ${commit.message}", color = tokens.fg, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text("${commit.timestamp} · ${commit.fileCount} file(s)", color = tokens.fgMuted, fontSize = 11.sp)
          }
        }
      }
    }
  }

  diffTarget?.let { change ->
    InlineDiffDialog(change = change, onDismiss = { diffTarget = null })
  }
}

@Composable
private fun InlineDiffDialog(change: ScmFileChange, onDismiss: () -> Unit) {
  val tokens = TitanTheme.tokens
  val oldLines = remember(change.oldContent) { change.oldContent.lines() }
  val newLines = remember(change.newContent) { change.newContent.lines() }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = tokens.bgEditor,
    title = { Text("Diff: ${change.path}", color = tokens.fgActive, fontSize = 14.sp) },
    text = {
      LazyColumn(modifier = Modifier.fillMaxWidth().height(320.dp)) {
        val maxLines = maxOf(oldLines.size, newLines.size)
        for (i in 0 until maxLines) {
          val oldL = oldLines.getOrNull(i)
          val newL = newLines.getOrNull(i)
          if (oldL == newL && newL != null) {
            item("eq_$i") {
              Text("  $newL", color = tokens.fgMuted, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
            }
          } else {
            if (oldL != null) {
              item("del_$i") {
                Box(modifier = Modifier.fillMaxWidth().background(tokens.gitDeleted.copy(alpha = 0.22f))) {
                  Text("- $oldL", color = tokens.gitDeleted, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                }
              }
            }
            if (newL != null) {
              item("add_$i") {
                Box(modifier = Modifier.fillMaxWidth().background(tokens.gitAdded.copy(alpha = 0.22f))) {
                  Text("+ $newL", color = tokens.gitAdded, fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Close", color = tokens.accent) }
    },
  )
}
