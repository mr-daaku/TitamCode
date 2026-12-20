package com.example.terminal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

private data class AnsiCell(
  val ch: Char,
  val fgIdx: Int? = null,
  val bgIdx: Int? = null,
  val fgRgb: Color? = null,
  val bgRgb: Color? = null,
  val bold: Boolean = false,
  val underline: Boolean = false,
)

/**
 * Full ANSI/VT100/256-color/truecolor terminal screen buffer with 10,000-line scrollback,
 * cursor position tracking, bell callback, and scrollback search (Section 6.2).
 */
class AnsiTerminalBuffer(
  private val maxScrollback: Int = 10_000,
  private val onBell: (() -> Unit)? = null,
) {
  private val lines = ArrayDeque<MutableList<AnsiCell>>().apply { addLast(mutableListOf()) }
  private var cursorRow = 0
  private var cursorCol = 0

  private var curFgIdx: Int? = null
  private var curBgIdx: Int? = null
  private var curFgRgb: Color? = null
  private var curBgRgb: Color? = null
  private var curBold = false
  private var curUnderline = false

  private val escBuffer = StringBuilder()
  private var parseState = ParseState.NORMAL

  private enum class ParseState { NORMAL, ESC, CSI, OSC }

  @Synchronized
  fun append(chunk: String) {
    for (ch in chunk) {
      when (parseState) {
        ParseState.NORMAL -> {
          when (ch) {
            '\u001b' -> {
              parseState = ParseState.ESC
              escBuffer.clear()
            }
            '\r' -> cursorCol = 0
            '\n' -> {
              cursorRow++
              cursorCol = 0
              ensureRow(cursorRow)
              trimScrollback()
            }
            '\b' -> if (cursorCol > 0) cursorCol--
            '\t' -> {
              val nextTab = ((cursorCol / 4) + 1) * 4
              while (cursorCol < nextTab) putChar(' ')
            }
            '\u0007' -> onBell?.invoke()
            else -> if (ch >= ' ') putChar(ch)
          }
        }
        ParseState.ESC -> {
          when (ch) {
            '[' -> {
              parseState = ParseState.CSI
              escBuffer.clear()
            }
            ']' -> {
              parseState = ParseState.OSC
              escBuffer.clear()
            }
            else -> parseState = ParseState.NORMAL
          }
        }
        ParseState.OSC -> {
          if (ch == '\u0007' || ch == '\\') {
            parseState = ParseState.NORMAL
          }
        }
        ParseState.CSI -> {
          if (ch in '@'..'~') {
            handleCsi(escBuffer.toString(), ch)
            parseState = ParseState.NORMAL
          } else {
            escBuffer.append(ch)
          }
        }
      }
    }
  }

  private fun putChar(ch: Char) {
    ensureRow(cursorRow)
    val row = lines[cursorRow]
    while (row.size <= cursorCol) row.add(AnsiCell(' '))
    row[cursorCol] = AnsiCell(ch, curFgIdx, curBgIdx, curFgRgb, curBgRgb, curBold, curUnderline)
    cursorCol++
  }

  private fun ensureRow(targetRow: Int) {
    while (lines.size <= targetRow) {
      lines.addLast(mutableListOf())
    }
  }

  private fun trimScrollback() {
    while (lines.size > maxScrollback) {
      lines.removeFirst()
      if (cursorRow > 0) cursorRow--
    }
  }

  private fun handleCsi(params: String, command: Char) {
    val cleanParams = params.removePrefix("?")
    val args = if (cleanParams.isEmpty()) emptyList() else cleanParams.split(';').mapNotNull { it.toIntOrNull() }
    when (command) {
      'm' -> applySgr(if (args.isEmpty()) listOf(0) else args)
      'J' -> {
        val mode = args.firstOrNull() ?: 0
        if (mode == 2 || mode == 3) {
          lines.clear()
          lines.addLast(mutableListOf())
          cursorRow = 0
          cursorCol = 0
        }
      }
      'K' -> {
        ensureRow(cursorRow)
        val row = lines[cursorRow]
        val mode = args.firstOrNull() ?: 0
        when (mode) {
          0 -> while (row.size > cursorCol) row.removeAt(row.lastIndex)
          1 -> for (i in 0 until minOf(cursorCol, row.size)) row[i] = AnsiCell(' ')
          2 -> row.clear()
        }
      }
      'H', 'f' -> {
        val r = ((args.getOrNull(0) ?: 1) - 1).coerceAtLeast(0)
        val c = ((args.getOrNull(1) ?: 1) - 1).coerceAtLeast(0)
        cursorRow = r
        cursorCol = c
        ensureRow(cursorRow)
      }
      'G' -> cursorCol = ((args.firstOrNull() ?: 1) - 1).coerceAtLeast(0)
      'A' -> cursorRow = (cursorRow - (args.firstOrNull() ?: 1)).coerceAtLeast(0)
      'B' -> {
        cursorRow += (args.firstOrNull() ?: 1)
        ensureRow(cursorRow)
      }
      'C' -> cursorCol += (args.firstOrNull() ?: 1)
      'D' -> cursorCol = (cursorCol - (args.firstOrNull() ?: 1)).coerceAtLeast(0)
    }
  }

  private fun applySgr(codes: List<Int>) {
    var i = 0
    while (i < codes.size) {
      when (val code = codes[i]) {
        0 -> {
          curFgIdx = null
          curBgIdx = null
          curFgRgb = null
          curBgRgb = null
          curBold = false
          curUnderline = false
        }
        1 -> curBold = true
        4 -> curUnderline = true
        22 -> curBold = false
        24 -> curUnderline = false
        in 30..37 -> { curFgIdx = code - 30; curFgRgb = null }
        39 -> { curFgIdx = null; curFgRgb = null }
        in 40..47 -> { curBgIdx = code - 40; curBgRgb = null }
        49 -> { curBgIdx = null; curBgRgb = null }
        in 90..97 -> { curFgIdx = code - 90 + 8; curFgRgb = null }
        in 100..107 -> { curBgIdx = code - 100 + 8; curBgRgb = null }
        38 -> {
          if (i + 2 < codes.size && codes[i + 1] == 5) {
            curFgRgb = xterm256Color(codes[i + 2]); curFgIdx = null; i += 2
          } else if (i + 4 < codes.size && codes[i + 1] == 2) {
            curFgRgb = Color(codes[i + 2].coerceIn(0, 255), codes[i + 3].coerceIn(0, 255), codes[i + 4].coerceIn(0, 255))
            curFgIdx = null; i += 4
          }
        }
        48 -> {
          if (i + 2 < codes.size && codes[i + 1] == 5) {
            curBgRgb = xterm256Color(codes[i + 2]); curBgIdx = null; i += 2
          } else if (i + 4 < codes.size && codes[i + 1] == 2) {
            curBgRgb = Color(codes[i + 2].coerceIn(0, 255), codes[i + 3].coerceIn(0, 255), codes[i + 4].coerceIn(0, 255))
            curBgIdx = null; i += 4
          }
        }
      }
      i++
    }
  }

  @Synchronized
  fun clear() {
    lines.clear()
    lines.addLast(mutableListOf())
    cursorRow = 0
    cursorCol = 0
  }

  @Synchronized
  fun lineCount(): Int = lines.size

  @Synchronized
  fun lastLines(count: Int): String =
    lines.takeLast(count).joinToString("\n") { row -> buildString { row.forEach { append(it.ch) } } }

  @Synchronized
  fun searchLines(query: String): List<Int> {
    if (query.isBlank()) return emptyList()
    val q = query.lowercase()
    return lines.mapIndexedNotNull { idx, row ->
      val text = buildString { row.forEach { append(it.ch) } }
      if (text.lowercase().contains(q)) idx else null
    }
  }

  @Synchronized
  fun toPlainText(): String = lines.joinToString("\n") { row ->
    buildString { row.forEach { append(it.ch) } }
  }

  @Synchronized
  fun toAnnotatedString(scheme: TerminalColorScheme, showCursor: Boolean = true, searchHighlight: String = ""): AnnotatedString {
    val builder = AnnotatedString.Builder()
    val palette = scheme.ansiPalette()

    lines.forEachIndexed { rowIdx, row ->
      if (rowIdx > 0) builder.append('\n')
      val rowStart = builder.length
      var runStart = builder.length
      var runFg: Color = scheme.foreground
      var runBg: Color = Color.Unspecified
      var runBold = false
      var runUnderline = false

      fun flushRun() {
        val end = builder.length
        if (end > runStart && (runFg != scheme.foreground || runBg != Color.Unspecified || runBold || runUnderline)) {
          builder.addStyle(
            SpanStyle(
              color = runFg,
              background = runBg,
              fontWeight = if (runBold) FontWeight.Bold else null,
              textDecoration = if (runUnderline) TextDecoration.Underline else null,
            ),
            runStart,
            end,
          )
        }
      }

      row.forEach { cell ->
        val cellFg = cell.fgRgb ?: cell.fgIdx?.let { palette.getOrNull(it) } ?: scheme.foreground
        val cellBg = cell.bgRgb ?: cell.bgIdx?.let { palette.getOrNull(it) } ?: Color.Unspecified
        if (cellFg != runFg || cellBg != runBg || cell.bold != runBold || cell.underline != runUnderline) {
          flushRun()
          runStart = builder.length
          runFg = cellFg
          runBg = cellBg
          runBold = cell.bold
          runUnderline = cell.underline
        }
        builder.append(cell.ch)
      }
      flushRun()

      if (searchHighlight.isNotBlank()) {
        val rowText = buildString { row.forEach { append(it.ch) } }
        val q = searchHighlight.lowercase()
        var from = 0
        while (true) {
          val hit = rowText.lowercase().indexOf(q, from)
          if (hit < 0) break
          builder.addStyle(
            SpanStyle(background = Color(0x99F9F1A5), color = Color.Black),
            rowStart + hit,
            rowStart + hit + q.length,
          )
          from = hit + q.length
        }
      }

      if (showCursor && rowIdx == cursorRow) {
        val cStart = builder.length
        builder.append("▋")
        builder.addStyle(SpanStyle(color = scheme.cursor), cStart, cStart + 1)
      }
    }
    return builder.toAnnotatedString()
  }

  private fun xterm256Color(index: Int): Color {
    val c = index.coerceIn(0, 255)
    if (c < 16) {
      val base = listOf(
        0x0C0C0C, 0xC50F1F, 0x13A10E, 0xC19C00, 0x0037DA, 0x881798, 0x3A96DD, 0xCCCCCC,
        0x767676, 0xE74856, 0x16C60C, 0xF9F1A5, 0x3B78FF, 0xB4009E, 0x61D6D6, 0xF2F2F2,
      )
      return Color(0xFF000000 or base[c].toLong())
    }
    if (c < 232) {
      val v = c - 16
      val r = (v / 36) * 51
      val g = ((v / 6) % 6) * 51
      val b = (v % 6) * 51
      return Color(r, g, b)
    }
    val gray = 8 + (c - 232) * 10
    return Color(gray, gray, gray)
  }
}
