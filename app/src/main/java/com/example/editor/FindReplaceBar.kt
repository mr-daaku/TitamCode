package com.example.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.TitanTheme

@Composable
fun FindReplaceBar(
  query: String,
  replacement: String,
  isRegex: Boolean,
  caseSensitive: Boolean,
  matchCount: Int,
  activeMatchIndex: Int,
  showReplace: Boolean,
  onQueryChange: (String) -> Unit,
  onReplacementChange: (String) -> Unit,
  onToggleRegex: () -> Unit,
  onToggleCase: () -> Unit,
  onPrevMatch: () -> Unit,
  onNextMatch: () -> Unit,
  onReplaceOne: () -> Unit,
  onReplaceAll: () -> Unit,
  onToggleShowReplace: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens

  Column(
    modifier = modifier
      .fillMaxWidth()
      .background(tokens.bgSidebar)
      .border(1.dp, tokens.border)
      .padding(horizontal = 8.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
      Box(
        modifier = Modifier
          .minimumInteractiveComponentSize()
          .clip(RoundedCornerShape(4.dp))
          .clickable(onClick = onToggleShowReplace)
          .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Filled.FindReplace,
          contentDescription = "Toggle replace row",
          tint = if (showReplace) tokens.accent else tokens.fgMuted,
          modifier = Modifier.size(18.dp),
        )
      }
      Box(
        modifier = Modifier
          .weight(1f)
          .height(34.dp)
          .clip(RoundedCornerShape(4.dp))
          .background(tokens.bgInput)
          .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
          .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
      ) {
        if (query.isEmpty()) {
          Text("Find", color = tokens.fgMuted, fontSize = 13.sp)
        }
        BasicTextField(
          value = query,
          onValueChange = onQueryChange,
          singleLine = true,
          cursorBrush = SolidColor(tokens.accent),
          textStyle = TextStyle(color = tokens.fg, fontSize = 13.sp),
          modifier = Modifier.fillMaxWidth().testTag("find_input"),
        )
      }
      Spacer(modifier = Modifier.width(6.dp))
      TogglePill("Aa", caseSensitive, onToggleCase, "Case sensitive")
      Spacer(modifier = Modifier.width(4.dp))
      TogglePill(".*", isRegex, onToggleRegex, "Use regular expression")
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text = if (matchCount == 0) "0/0" else "${activeMatchIndex + 1}/$matchCount",
        color = tokens.fgMuted,
        fontSize = 11.sp,
      )
      IconButton(onClick = onPrevMatch, modifier = Modifier.testTag("find_prev")) {
        Icon(Icons.Filled.ArrowUpward, contentDescription = "Previous match", tint = tokens.fg, modifier = Modifier.size(16.dp))
      }
      IconButton(onClick = onNextMatch, modifier = Modifier.testTag("find_next")) {
        Icon(Icons.Filled.ArrowDownward, contentDescription = "Next match", tint = tokens.fg, modifier = Modifier.size(16.dp))
      }
      IconButton(onClick = onClose, modifier = Modifier.testTag("find_close")) {
        Icon(Icons.Filled.Close, contentDescription = "Close find", tint = tokens.fgMuted, modifier = Modifier.size(16.dp))
      }
    }

    if (showReplace) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(
          modifier = Modifier
            .weight(1f)
            .height(34.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(tokens.bgInput)
            .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp),
          contentAlignment = Alignment.CenterStart,
        ) {
          if (replacement.isEmpty()) {
            Text("Replace", color = tokens.fgMuted, fontSize = 13.sp)
          }
          BasicTextField(
            value = replacement,
            onValueChange = onReplacementChange,
            singleLine = true,
            cursorBrush = SolidColor(tokens.accent),
            textStyle = TextStyle(color = tokens.fg, fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth().testTag("replace_input"),
          )
        }
        Spacer(modifier = Modifier.width(6.dp))
        ActionPill("Replace", onReplaceOne, "replace_one_btn")
        Spacer(modifier = Modifier.width(4.dp))
        ActionPill("All", onReplaceAll, "replace_all_btn")
      }
    }
  }
}

@Composable
private fun TogglePill(label: String, active: Boolean, onClick: () -> Unit, contentDesc: String) {
  val tokens = TitanTheme.tokens
  Box(
    modifier = Modifier
      .minimumInteractiveComponentSize()
      .clip(RoundedCornerShape(4.dp))
      .background(if (active) tokens.accent.copy(alpha = 0.28f) else tokens.bgInput)
      .border(1.dp, if (active) tokens.accent else tokens.border, RoundedCornerShape(4.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 8.dp, vertical = 6.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text = label,
      color = if (active) tokens.fgActive else tokens.fgMuted,
      fontSize = 12.sp,
      fontWeight = FontWeight.SemiBold,
    )
  }
}

@Composable
private fun ActionPill(label: String, onClick: () -> Unit, tag: String) {
  val tokens = TitanTheme.tokens
  Box(
    modifier = Modifier
      .minimumInteractiveComponentSize()
      .clip(RoundedCornerShape(4.dp))
      .background(tokens.accent)
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 6.dp)
      .testTag(tag),
    contentAlignment = Alignment.Center,
  ) {
    Text(text = label, color = tokens.fgStatusBar, fontSize = 12.sp, fontWeight = FontWeight.Medium)
  }
}
