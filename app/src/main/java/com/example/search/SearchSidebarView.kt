package com.example.search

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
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
import com.example.ui.theme.TitanTheme
import com.example.workbench.SearchFileResult

@Composable
fun SearchSidebarView(
  results: List<SearchFileResult>,
  onRunSearch: (query: String, isRegex: Boolean, caseSensitive: Boolean, wholeWord: Boolean, includeGlob: String, excludeGlob: String) -> Unit,
  onOpenMatch: (path: String, line: Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  var query by remember { mutableStateOf("") }
  var includeGlob by remember { mutableStateOf("") }
  var excludeGlob by remember { mutableStateOf("") }
  var isRegex by remember { mutableStateOf(false) }
  var caseSensitive by remember { mutableStateOf(false) }
  var wholeWord by remember { mutableStateOf(false) }

  fun trigger() {
    onRunSearch(query, isRegex, caseSensitive, wholeWord, includeGlob, excludeGlob)
  }

  Column(modifier = modifier.fillMaxSize().background(tokens.bgSidebar)) {
    Text(
      text = "SEARCH",
      color = tokens.fgMuted,
      fontSize = 11.sp,
      fontWeight = FontWeight.SemiBold,
      letterSpacing = 0.8.sp,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
    )

    Column(
      modifier = Modifier.padding(horizontal = 10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      SearchFieldBox(
        value = query,
        placeholder = "Search across files...",
        onValueChange = {
          query = it
          trigger()
        },
        tag = "workspace_search_input",
      )
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        SearchToggleChip("Aa", caseSensitive) {
          caseSensitive = !caseSensitive
          trigger()
        }
        SearchToggleChip("ab", wholeWord) {
          wholeWord = !wholeWord
          trigger()
        }
        SearchToggleChip(".*", isRegex) {
          isRegex = !isRegex
          trigger()
        }
      }
      SearchFieldBox(
        value = includeGlob,
        placeholder = "files to include (e.g. *.js)",
        onValueChange = {
          includeGlob = it
          trigger()
        },
        tag = "search_include_input",
      )
      SearchFieldBox(
        value = excludeGlob,
        placeholder = "files to exclude (e.g. *.md)",
        onValueChange = {
          excludeGlob = it
          trigger()
        },
        tag = "search_exclude_input",
      )
    }

    Spacer(modifier = Modifier.height(8.dp))
    HorizontalDivider(color = tokens.border, thickness = 1.dp)

    val totalHits = results.sumOf { it.matches.size }
    Text(
      text = if (query.isBlank()) "Enter text to search workspace" else "$totalHits result(s) in ${results.size} file(s)",
      color = tokens.fgMuted,
      fontSize = 11.sp,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
    )

    LazyColumn(modifier = Modifier.fillMaxSize()) {
      results.forEach { fileResult ->
        item(key = "hdr_${fileResult.path}") {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .background(tokens.bgHover.copy(alpha = 0.5f))
              .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(fileResult.path, color = tokens.fgActive, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(fileResult.matches.size.toString(), color = tokens.fgMuted, fontSize = 11.sp)
          }
        }
        items(fileResult.matches, key = { "${fileResult.path}:${it.line}:${it.preview}" }) { m ->
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clickable { onOpenMatch(fileResult.path, m.line) }
              .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "${m.line}:",
              color = tokens.accent,
              fontSize = 11.sp,
              modifier = Modifier.width(34.dp),
            )
            Text(
              text = m.preview,
              color = tokens.fg,
              fontSize = 12.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SearchFieldBox(
  value: String,
  placeholder: String,
  onValueChange: (String) -> Unit,
  tag: String,
) {
  val tokens = TitanTheme.tokens
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .height(34.dp)
      .clip(RoundedCornerShape(4.dp))
      .background(tokens.bgInput)
      .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
      .padding(horizontal = 8.dp),
    contentAlignment = Alignment.CenterStart,
  ) {
    if (value.isEmpty()) {
      Text(placeholder, color = tokens.fgMuted, fontSize = 12.sp)
    }
    BasicTextField(
      value = value,
      onValueChange = onValueChange,
      singleLine = true,
      cursorBrush = SolidColor(tokens.accent),
      textStyle = TextStyle(color = tokens.fg, fontSize = 12.sp),
      modifier = Modifier.fillMaxWidth().testTag(tag),
    )
  }
}

@Composable
private fun SearchToggleChip(label: String, active: Boolean, onClick: () -> Unit) {
  val tokens = TitanTheme.tokens
  Box(
    modifier = Modifier
      .minimumInteractiveComponentSize()
      .clip(RoundedCornerShape(4.dp))
      .background(if (active) tokens.accent.copy(alpha = 0.25f) else tokens.bgInput)
      .border(1.dp, if (active) tokens.accent else tokens.border, RoundedCornerShape(4.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 6.dp),
  ) {
    Text(label, color = if (active) tokens.fgActive else tokens.fgMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
  }
}
