package com.example.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.filled.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.fs.CodeLanguage
import com.example.fs.EditorTab
import com.example.settings.TitanSettings
import com.example.ui.theme.TitanTheme
import com.example.ui.theme.toFontFamily
import kotlin.math.max

private val autocompleteBaseKeywords = listOf(
  "const", "let", "function", "return", "if", "else", "for", "while", "async", "await",
  "import", "export", "console.log", "document", "class", "interface", "def", "print",
  "val", "var", "fun", "when", "true", "false", "null", "try", "catch",
)

@Composable
fun CodeEditorPane(
  tab: EditorTab?,
  settings: TitanSettings,
  findQuery: String,
  findRegex: Boolean,
  findCaseSensitive: Boolean,
  activeMatchIndex: Int,
  scrollToLineRequest: Pair<Int, Long>?,
  onContentChange: (newText: String, cursor: Int, selectionEnd: Int) -> Unit,
  onCursorChange: (cursor: Int, selectionEnd: Int) -> Unit,
  onUndo: () -> Unit,
  onRedo: () -> Unit,
  onToggleFind: () -> Unit,
  onToggleWordWrap: () -> Unit,
  onToggleMinimap: () -> Unit,
  onToggleFoldLine: (Int) -> Unit,
  onOpenCommandPalette: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val tokens = TitanTheme.tokens
  val haptics = LocalHapticFeedback.current

  if (tab == null) {
    EmptyEditorWelcome(
      onOpenPalette = onOpenCommandPalette,
      modifier = modifier,
    )
    return
  }

  val codeFont = settings.fontFamily.toFontFamily()
  val fontSize = settings.fontSizeSp.sp
  val lineHeight = (settings.fontSizeSp * 1.5f).sp

  val verticalScroll = rememberScrollState()
  val horizontalScroll = rememberScrollState()
  var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

  var fieldValue by remember(tab.path) {
    mutableStateOf(
      TextFieldValue(
        text = tab.content,
        selection = TextRange(
          tab.cursorIndex.coerceIn(0, tab.content.length),
          tab.selectionEnd.coerceIn(0, tab.content.length),
        ),
      )
    )
  }

  // Sync external edits (undo/redo/replace) into fieldValue
  LaunchedEffect(tab.content, tab.cursorIndex, tab.selectionEnd) {
    if (fieldValue.text != tab.content ||
      fieldValue.selection.start != tab.cursorIndex ||
      fieldValue.selection.end != tab.selectionEnd
    ) {
      fieldValue = TextFieldValue(
        text = tab.content,
        selection = TextRange(
          tab.cursorIndex.coerceIn(0, tab.content.length),
          tab.selectionEnd.coerceIn(0, tab.content.length),
        ),
      )
    }
  }

  // Handle jump-to-line requests
  LaunchedEffect(scrollToLineRequest) {
    val req = scrollToLineRequest ?: return@LaunchedEffect
    val targetLine = (req.first - 1).coerceAtLeast(0)
    val layout = textLayoutResult
    if (layout != null && targetLine < layout.lineCount) {
      verticalScroll.animateScrollTo(layout.getLineTop(targetLine).toInt().coerceAtLeast(0))
    } else {
      val approxLinePx = settings.fontSizeSp * 1.5f * 2.5f
      verticalScroll.animateScrollTo((targetLine * approxLinePx).toInt())
    }
  }

  val activeBrackets = remember(fieldValue.text, fieldValue.selection.start) {
    SyntaxHighlighter.findMatchingBracketPair(fieldValue.text, fieldValue.selection.start)
  }

  val highlighted = remember(
    fieldValue.text,
    tab.language,
    tab.maskEnvValues,
    tokens,
    findQuery,
    findRegex,
    findCaseSensitive,
    activeMatchIndex,
    activeBrackets,
  ) {
    SyntaxHighlighter.highlight(
      text = fieldValue.text,
      language = tab.language,
      tokens = tokens,
      findQuery = findQuery,
      findRegex = findRegex,
      findCaseSensitive = findCaseSensitive,
      activeMatchIndex = activeMatchIndex,
      activeBracketOffsets = activeBrackets,
      maskEnvValues = tab.isDotenv && tab.maskEnvValues,
    )
  }

  val visualTransformation = remember(highlighted) {
    VisualTransformation { _ ->
      TransformedText(highlighted, OffsetMapping.Identity)
    }
  }

  val lines = remember(fieldValue.text) { fieldValue.text.split('\n') }
  val (cursorLine, _) = remember(fieldValue.text, fieldValue.selection.start) {
    offsetToLineCol(fieldValue.text, fieldValue.selection.start)
  }

  // Foldable header detection (1-based line numbers)
  val foldableStarts = remember(lines, tab.language) {
    buildSet {
      lines.forEachIndexed { idx, lineText ->
        val trimmed = lineText.trimEnd()
        if (trimmed.endsWith("{") || (tab.language == CodeLanguage.PYTHON && trimmed.endsWith(":"))) {
          add(idx + 1)
        }
      }
    }
  }

  // Autocomplete prefix + suggestions
  val currentPrefix = remember(fieldValue.text, fieldValue.selection.start) {
    extractWordPrefix(fieldValue.text, fieldValue.selection.start)
  }
  val suggestions = remember(currentPrefix, fieldValue.text, tab.language) {
    if (currentPrefix.length < 2) emptyList()
    else {
      val docWords = Regex("[A-Za-z_][A-Za-z0-9_]{2,}")
        .findAll(fieldValue.text)
        .map { it.value }
        .toSet()
      (autocompleteBaseKeywords + docWords)
        .distinct()
        .filter { it.startsWith(currentPrefix, ignoreCase = true) && it != currentPrefix }
        .sortedBy { it.length }
        .take(6)
    }
  }

  Column(modifier = modifier.fillMaxSize().background(tokens.bgEditor)) {
    // Main editor + gutter + optional minimap
    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
      // Line numbers gutter
      Column(
        modifier = Modifier
          .width(50.dp)
          .fillMaxHeight()
          .background(tokens.bgEditor)
          .verticalScroll(verticalScroll)
          .padding(top = 8.dp, bottom = 8.dp, end = 6.dp),
        horizontalAlignment = Alignment.End,
      ) {
        val lineHeightDp = (settings.fontSizeSp * 1.5f).dp
        lines.forEachIndexed { idx, _ ->
          val lineNum = idx + 1
          val isCurrent = lineNum == cursorLine
          val isFoldable = lineNum in foldableStarts
          val isFolded = lineNum in tab.foldedLines
          Row(
            modifier = Modifier
              .height(lineHeightDp)
              .fillMaxWidth()
              .clickable(enabled = isFoldable) { onToggleFoldLine(lineNum) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
          ) {
            Text(
              text = lineNum.toString(),
              color = if (isCurrent) tokens.lineNumberActive else tokens.lineNumber,
              fontFamily = codeFont,
              fontSize = (settings.fontSizeSp - 2).coerceAtLeast(9).sp,
              textAlign = TextAlign.End,
              modifier = Modifier.weight(1f),
            )
            if (isFoldable) {
              Icon(
                imageVector = if (isFolded) Icons.Filled.KeyboardArrowRight else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (isFolded) "Unfold line $lineNum" else "Fold line $lineNum",
                tint = tokens.fgMuted,
                modifier = Modifier.size(12.dp),
              )
            } else {
              Spacer(modifier = Modifier.width(12.dp))
            }
          }
        }
      }

      Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(tokens.border.copy(alpha = 0.5f)))

      // Code Text Area
      val scrollContainerModifier = if (settings.wordWrap) {
        Modifier
          .weight(1f)
          .fillMaxHeight()
          .verticalScroll(verticalScroll)
      } else {
        Modifier
          .weight(1f)
          .fillMaxHeight()
          .verticalScroll(verticalScroll)
          .horizontalScroll(horizontalScroll)
      }

      Box(
        modifier = scrollContainerModifier
          .drawBehind {
            val layout = textLayoutResult ?: return@drawBehind
            val lineIdx = (cursorLine - 1).coerceIn(0, max(0, layout.lineCount - 1))
            if (layout.lineCount > 0) {
              val top = layout.getLineTop(lineIdx)
              val bottom = layout.getLineBottom(lineIdx)
              drawRect(
                color = tokens.bgLineHighlight,
                topLeft = Offset(0f, top + 8.dp.toPx()),
                size = Size(size.width, bottom - top),
              )
            }
            // Subtle indent guides every tabSize chars
            val spaceWidth = layout.multiParagraph.getHorizontalPosition(0, true).let {
              16.dp.toPx() * (settings.tabSize / 2f)
            }
            val guideColor = tokens.border.copy(alpha = 0.45f)
            for (g in 1..6) {
              val x = 8.dp.toPx() + g * spaceWidth * 2f
              if (x < size.width) {
                drawLine(
                  color = guideColor,
                  start = Offset(x, 0f),
                  end = Offset(x, size.height),
                  strokeWidth = 1f,
                )
              }
            }
            // Subtle 1px/1dp outline around matched bracket pairs (VS Code style)
            val padX = 8.dp.toPx()
            val padY = 8.dp.toPx()
            activeBrackets.forEach { offset ->
              if (offset in 0 until fieldValue.text.length) {
                runCatching {
                  val box = layout.getBoundingBox(offset)
                  drawRect(
                    color = tokens.accent.copy(alpha = 0.85f),
                    topLeft = Offset(box.left + padX, box.top + padY),
                    size = Size(box.width.coerceAtLeast(6f), box.height),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
                  )
                }
              }
            }
          }
          .padding(horizontal = 8.dp, vertical = 8.dp),
      ) {
        BasicTextField(
          value = fieldValue,
          onValueChange = { incoming ->
            val oldText = fieldValue.text
            val processed = if (incoming.text != oldText) {
              applySmartEdits(oldText, incoming, settings.tabSize)
            } else {
              incoming
            }
            fieldValue = processed
            if (processed.text != oldText) {
              onContentChange(processed.text, processed.selection.start, processed.selection.end)
            } else {
              onCursorChange(processed.selection.start, processed.selection.end)
            }
          },
          textStyle = TextStyle(
            color = tokens.fg,
            fontFamily = codeFont,
            fontSize = fontSize,
            lineHeight = lineHeight,
          ),
          cursorBrush = SolidColor(tokens.accent),
          visualTransformation = visualTransformation,
          onTextLayout = { textLayoutResult = it },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("code_editor_field"),
        )
      }

      // Optional Minimap
      if (settings.minimapEnabled) {
        Box(
          modifier = Modifier
            .width(56.dp)
            .fillMaxHeight()
            .background(tokens.bgSidebar.copy(alpha = 0.65f))
            .border(1.dp, tokens.border.copy(alpha = 0.4f)),
        ) {
          Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
            val totalLines = lines.size.coerceAtLeast(1)
            val stepY = (size.height / totalLines.coerceAtLeast(30)).coerceIn(2f, 5f)
            lines.take(220).forEachIndexed { idx, lineText ->
              val indent = lineText.takeWhile { it == ' ' || it == '\t' }.length
              val len = (lineText.trim().length * 1.4f).coerceAtMost(size.width - indent * 1.5f)
              if (len > 0f) {
                val barColor = when {
                  lineText.trimStart().startsWith("//") || lineText.trimStart().startsWith("#") -> tokens.tokComment
                  lineText.contains("function") || lineText.contains("fun ") || lineText.contains("def ") -> tokens.tokFunction
                  else -> tokens.fgMuted
                }.copy(alpha = 0.65f)
                drawRect(
                  color = barColor,
                  topLeft = Offset((indent * 1.5f).coerceAtMost(size.width - 4f), idx * stepY),
                  size = Size(len, (stepY * 0.6f).coerceAtLeast(1.5f)),
                )
              }
            }
          }
        }
      }
    }

    HorizontalDivider(color = tokens.border, thickness = 1.dp)

    // Autocomplete suggestion strip (when typing prefix >= 2 chars)
    if (suggestions.isNotEmpty()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(tokens.bgSidebar)
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(Icons.Filled.Code, contentDescription = null, tint = tokens.accent, modifier = Modifier.size(14.dp))
        suggestions.forEach { suggestion ->
          Box(
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .clip(RoundedCornerShape(4.dp))
              .background(tokens.bgInput)
              .border(1.dp, tokens.border, RoundedCornerShape(4.dp))
              .clickable {
                val cursor = fieldValue.selection.start
                val start = (cursor - currentPrefix.length).coerceAtLeast(0)
                val updated = fieldValue.text.replaceRange(start, cursor, suggestion)
                val nextCursor = start + suggestion.length
                val nextVal = TextFieldValue(updated, TextRange(nextCursor))
                fieldValue = nextVal
                onContentChange(updated, nextCursor, nextCursor)
              }
              .padding(horizontal = 8.dp, vertical = 4.dp),
          ) {
            Text(text = suggestion, color = tokens.tokFunction, fontFamily = codeFont, fontSize = 12.sp)
          }
        }
      }
      HorizontalDivider(color = tokens.border, thickness = 1.dp)
    }

    // Floating Mobile Editing Toolbar (Undo, Redo, Tab, Shift-Tab, Quick Symbols, Find, Wrap, Minimap)
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .background(tokens.bgSidebar)
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 4.dp, vertical = 2.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(
        onClick = {
          if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          onUndo()
        },
        enabled = tab.undoStack.isNotEmpty(),
        modifier = Modifier.testTag("toolbar_undo"),
      ) {
        Icon(
          Icons.AutoMirrored.Filled.Undo,
          contentDescription = "Undo",
          tint = if (tab.undoStack.isNotEmpty()) tokens.fg else tokens.fgMuted.copy(alpha = 0.4f),
          modifier = Modifier.size(18.dp),
        )
      }
      IconButton(
        onClick = {
          if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          onRedo()
        },
        enabled = tab.redoStack.isNotEmpty(),
        modifier = Modifier.testTag("toolbar_redo"),
      ) {
        Icon(
          Icons.AutoMirrored.Filled.Redo,
          contentDescription = "Redo",
          tint = if (tab.redoStack.isNotEmpty()) tokens.fg else tokens.fgMuted.copy(alpha = 0.4f),
          modifier = Modifier.size(18.dp),
        )
      }
      IconButton(
        onClick = {
          val (nextText, nextPos) = indentCurrentLine(fieldValue.text, fieldValue.selection.start, settings.tabSize, indent = true)
          fieldValue = TextFieldValue(nextText, TextRange(nextPos))
          onContentChange(nextText, nextPos, nextPos)
        },
        modifier = Modifier.testTag("toolbar_tab"),
      ) {
        Icon(Icons.AutoMirrored.Filled.FormatIndentIncrease, contentDescription = "Indent line", tint = tokens.fg, modifier = Modifier.size(18.dp))
      }
      IconButton(
        onClick = {
          val (nextText, nextPos) = indentCurrentLine(fieldValue.text, fieldValue.selection.start, settings.tabSize, indent = false)
          fieldValue = TextFieldValue(nextText, TextRange(nextPos))
          onContentChange(nextText, nextPos, nextPos)
        },
        modifier = Modifier.testTag("toolbar_shift_tab"),
      ) {
        Icon(Icons.AutoMirrored.Filled.FormatIndentDecrease, contentDescription = "Outdent line", tint = tokens.fg, modifier = Modifier.size(18.dp))
      }

      listOf("{", "}", "(", ")", "[", "]", ";", "=", "=>", "\"", "/").forEach { sym ->
        Box(
          modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(4.dp))
            .clickable {
              if (settings.hapticFeedback) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              val start = fieldValue.selection.start.coerceIn(0, fieldValue.text.length)
              val end = fieldValue.selection.end.coerceIn(0, fieldValue.text.length)
              val updated = fieldValue.text.replaceRange(minOf(start, end), maxOf(start, end), sym)
              val nextPos = minOf(start, end) + sym.length
              fieldValue = TextFieldValue(updated, TextRange(nextPos))
              onContentChange(updated, nextPos, nextPos)
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(text = sym, color = tokens.fg, fontFamily = codeFont, fontSize = 13.sp)
        }
      }

      IconButton(onClick = onToggleFind, modifier = Modifier.testTag("toolbar_find")) {
        Icon(Icons.Filled.Search, contentDescription = "Find and replace", tint = tokens.fg, modifier = Modifier.size(18.dp))
      }
      IconButton(onClick = onToggleWordWrap, modifier = Modifier.testTag("toolbar_wrap")) {
        Icon(
          Icons.AutoMirrored.Filled.WrapText,
          contentDescription = "Toggle word wrap",
          tint = if (settings.wordWrap) tokens.accent else tokens.fgMuted,
          modifier = Modifier.size(18.dp),
        )
      }
      IconButton(onClick = onToggleMinimap, modifier = Modifier.testTag("toolbar_minimap")) {
        Icon(
          Icons.Filled.Map,
          contentDescription = "Toggle minimap",
          tint = if (settings.minimapEnabled) tokens.accent else tokens.fgMuted,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

@Composable
private fun EmptyEditorWelcome(onOpenPalette: () -> Unit, modifier: Modifier = Modifier) {
  val tokens = TitanTheme.tokens
  Box(
    modifier = modifier.fillMaxSize().background(tokens.bgEditor).padding(24.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Icon(
        imageVector = Icons.Filled.Code,
        contentDescription = null,
        tint = tokens.accent,
        modifier = Modifier.size(56.dp),
      )
      Text("TitanCode", color = tokens.fgActive, fontSize = 22.sp)
      Text(
        "Open a file from Explorer or launch the Command Palette",
        color = tokens.fgMuted,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
      )
      Spacer(modifier = Modifier.height(6.dp))
      Box(
        modifier = Modifier
          .minimumInteractiveComponentSize()
          .clip(RoundedCornerShape(4.dp))
          .background(tokens.accent)
          .clickable(onClick = onOpenPalette)
          .padding(horizontal = 16.dp, vertical = 10.dp)
          .testTag("welcome_open_palette"),
      ) {
        Text("Open Command Palette (⌘P)", color = tokens.fgStatusBar, fontSize = 13.sp)
      }
    }
  }
}

fun offsetToLineCol(text: String, offset: Int): Pair<Int, Int> {
  val clamped = offset.coerceIn(0, text.length)
  var line = 1
  var lastNewline = -1
  for (i in 0 until clamped) {
    if (text[i] == '\n') {
      line++
      lastNewline = i
    }
  }
  return line to (clamped - lastNewline)
}

fun lineToOffset(text: String, lineNumber: Int): Int {
  if (lineNumber <= 1) return 0
  var line = 1
  for (i in text.indices) {
    if (text[i] == '\n') {
      line++
      if (line == lineNumber) return i + 1
    }
  }
  return text.length
}

private fun extractWordPrefix(text: String, cursor: Int): String {
  val safeCursor = cursor.coerceIn(0, text.length)
  var start = safeCursor
  while (start > 0 && (text[start - 1].isLetterOrDigit() || text[start - 1] == '_' || text[start - 1] == '.')) {
    start--
  }
  return text.substring(start, safeCursor)
}

private fun applySmartEdits(oldText: String, incoming: TextFieldValue, tabSize: Int): TextFieldValue {
  val newText = incoming.text
  if (newText.length != oldText.length + 1) return incoming
  val cursor = incoming.selection.start
  if (cursor <= 0 || cursor > newText.length) return incoming
  val inserted = newText[cursor - 1]

  // Auto-indent on newline
  if (inserted == '\n') {
    val prevLineStart = newText.lastIndexOf('\n', cursor - 2).let { if (it == -1) 0 else it + 1 }
    val prevLine = newText.substring(prevLineStart, cursor - 1)
    val baseIndent = prevLine.takeWhile { it == ' ' || it == '\t' }
    val extra = if (prevLine.trimEnd().endsWith("{") || prevLine.trimEnd().endsWith(":")) " ".repeat(tabSize) else ""
    val indent = baseIndent + extra
    if (indent.isNotEmpty()) {
      val withIndent = newText.substring(0, cursor) + indent + newText.substring(cursor)
      return TextFieldValue(withIndent, TextRange(cursor + indent.length))
    }
  }

  // Auto-close brackets & quotes
  val closeChar = when (inserted) {
    '(' -> ')'
    '[' -> ']'
    '{' -> '}'
    '"' -> '"'
    '\'' -> '\''
    else -> null
  }
  if (closeChar != null) {
    val nextChar = newText.getOrNull(cursor)
    if (nextChar == null || nextChar.isWhitespace() || nextChar in setOf(')', ']', '}', ',', ';')) {
      val withClose = newText.substring(0, cursor) + closeChar + newText.substring(cursor)
      return TextFieldValue(withClose, TextRange(cursor))
    }
  }
  return incoming
}

private fun indentCurrentLine(text: String, cursor: Int, tabSize: Int, indent: Boolean): Pair<String, Int> {
  val safeCursor = cursor.coerceIn(0, text.length)
  val lineStart = text.lastIndexOf('\n', (safeCursor - 1).coerceAtLeast(0)).let {
    if (safeCursor == 0 || it == -1) 0 else it + 1
  }
  val spaces = " ".repeat(tabSize)
  return if (indent) {
    val updated = text.substring(0, lineStart) + spaces + text.substring(lineStart)
    updated to (safeCursor + tabSize)
  } else {
    var removeCount = 0
    while (removeCount < tabSize && lineStart + removeCount < text.length && text[lineStart + removeCount] == ' ') {
      removeCount++
    }
    if (removeCount == 0 && lineStart < text.length && text[lineStart] == '\t') removeCount = 1
    val updated = text.removeRange(lineStart, lineStart + removeCount)
    updated to (safeCursor - removeCount).coerceAtLeast(lineStart)
  }
}
