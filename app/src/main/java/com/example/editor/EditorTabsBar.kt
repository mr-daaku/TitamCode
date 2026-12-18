package com.example.editor

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fs.EditorTab
import com.example.fs.FileTypeCatalog
import com.example.ui.theme.TitanDesignTokens
import com.example.ui.theme.TitanTheme

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EditorTabsAndBreadcrumbs(
  tabs: List<EditorTab>,
  activePath: String?,
  projectName: String = "workspace",
  onSelectTab: (String) -> Unit,
  onCloseTab: (String) -> Unit,
  onCloseOthers: (String) -> Unit,
  onCloseSaved: () -> Unit,
  onBreadcrumbClick: () -> Unit,
  onToggleMaskEnv: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  val clipboard = LocalClipboardManager.current

  Column(modifier = modifier.fillMaxWidth().background(tokens.bgTabInactive)) {
    if (tabs.isNotEmpty()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .height(40.dp)
          .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        tabs.forEach { tab ->
          val isActive = tab.path == activePath
          var menuExpanded by remember(tab.path) { mutableStateOf(false) }
          Box(
            modifier = Modifier
              .fillMaxHeight()
              .background(if (isActive) tokens.bgTabActive else tokens.bgTabInactive)
              .combinedClickable(
                onClick = { onSelectTab(tab.path) },
                onLongClick = { menuExpanded = true },
              )
              .testTag("editor_tab_${tab.name}"),
          ) {
            Column(modifier = Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
              if (isActive) {
                Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(tokens.accent))
              } else {
                Spacer(modifier = Modifier.height(2.dp))
              }
              Row(
                modifier = Modifier.padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                FileIconBadge(tab.name, tokens)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = tab.name,
                  color = if (isActive) tokens.fgActive else tokens.fgMuted,
                  fontSize = 13.sp,
                  fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.width(6.dp))
                if (tab.isDirty) {
                  Box(
                    modifier = Modifier
                      .size(7.dp)
                      .clip(CircleShape)
                      .background(tokens.fgActive)
                  )
                  Spacer(modifier = Modifier.width(2.dp))
                }
                IconButton(
                  onClick = { onCloseTab(tab.path) },
                  modifier = Modifier.testTag("close_tab_${tab.name}"),
                ) {
                  Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close ${tab.name}",
                    tint = tokens.fgMuted,
                    modifier = Modifier.size(14.dp),
                  )
                }
              }
              Spacer(modifier = Modifier.height(1.dp))
            }

            DropdownMenu(
              expanded = menuExpanded,
              onDismissRequest = { menuExpanded = false },
              modifier = Modifier.background(tokens.bgSidebar),
            ) {
              DropdownMenuItem(
                text = { Text("Close", color = tokens.fg) },
                onClick = {
                  menuExpanded = false
                  onCloseTab(tab.path)
                },
              )
              DropdownMenuItem(
                text = { Text("Close Others", color = tokens.fg) },
                onClick = {
                  menuExpanded = false
                  onCloseOthers(tab.path)
                },
              )
              DropdownMenuItem(
                text = { Text("Close Saved", color = tokens.fg) },
                onClick = {
                  menuExpanded = false
                  onCloseSaved()
                },
              )
              DropdownMenuItem(
                text = { Text("Copy Path", color = tokens.fg) },
                onClick = {
                  menuExpanded = false
                  clipboard.setText(AnnotatedString(tab.path))
                },
              )
            }
          }
          Box(
            modifier = Modifier
              .width(1.dp)
              .fillMaxHeight()
              .background(tokens.border)
          )
        }
      }

      // Breadcrumbs + Dotenv reveal toggle
      val activeTab = tabs.firstOrNull { it.path == activePath }
      if (activeTab != null) {
        val segments = listOf(projectName) + activeTab.path.split('/').filter { it.isNotEmpty() }
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .background(tokens.bgEditor)
            .padding(horizontal = 10.dp, vertical = 2.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .combinedClickable(onClick = onBreadcrumbClick)
              .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            segments.forEachIndexed { idx, segment ->
              if (idx > 0) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                  contentDescription = null,
                  tint = tokens.fgMuted,
                  modifier = Modifier.size(14.dp),
                )
              }
              Text(
                text = segment,
                color = if (idx == segments.lastIndex) tokens.fg else tokens.fgMuted,
                fontSize = 11.sp,
              )
            }
          }

          if (activeTab.isDotenv) {
            Row(
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(4.dp))
                .background(tokens.bgInput)
                .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
                .clickable { onToggleMaskEnv(activeTab.path) }
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .testTag("dotenv_mask_toggle"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector = if (activeTab.maskEnvValues) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                contentDescription = if (activeTab.maskEnvValues) "Reveal env values" else "Mask env values",
                tint = tokens.warning,
                modifier = Modifier.size(14.dp),
              )
              Text(
                text = if (activeTab.maskEnvValues) "Masked" else "Visible",
                color = tokens.fg,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
              )
            }
          }
        }
      }
      HorizontalDivider(color = tokens.border, thickness = 1.dp)
    }
  }
}

@Composable
fun FileIconBadge(fileName: String, tokens: TitanDesignTokens) {
  val meta = remember(fileName) { FileTypeCatalog.resolveFile(fileName) }
  Row(
    modifier = Modifier
      .clip(RoundedCornerShape(3.dp))
      .background(meta.color.copy(alpha = 0.16f))
      .padding(horizontal = 4.dp, vertical = 1.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(3.dp),
  ) {
    Text(text = meta.emoji, fontSize = 10.sp)
    Text(
      text = meta.badge,
      color = meta.color,
      fontSize = 9.sp,
      fontWeight = FontWeight.Bold,
    )
  }
}
