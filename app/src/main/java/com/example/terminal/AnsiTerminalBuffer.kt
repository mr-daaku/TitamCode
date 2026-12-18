package com.example.terminal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.example.ui.theme.TitanDesignTokens

private data class AnsiCell(
  val ch: Char,
  val fgIdx: Int? = null,
  val bgIdx: Int? = null,
  val fgRgb: Color? = null,
  val bgRgb: Color? = null,
  val bold: Boolean = false,
  val underline: Boolean = false,
)

class AnsiTerminalBuffer(private val maxScrollback: Int = 5000) {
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
            '\u0007' -> Unit // BEL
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
      'G' -> {
        cursorCol = ((args.firstOrNull() ?: 1) - 1).coerceAtLeast(0)
      }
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
        in 30..37 -> {
          curFgIdx = code - 30
          curFgRgb = null
        }
        39 -> {
          curFgIdx = null
          curFgRgb = null
        }
        in 40..47 -> {
          curBgIdx = code - 40
          curBgRgb = null
        }
        49 -> {
          curBgIdx = null
          curBgRgb = null
        }
        in 90..97 -> {
          curFgIdx = code - 90 + 8
          curFgRgb = null
        }
        in 100..107 -> {
          curBgIdx = code - 100 + 8
          curBgRgb = null
        }
        38 -> {
          if (i + 2 < codes.size && codes[i + 1] == 5) {
            curFgRgb = xterm256Color(codes[i + 2])
            curFgIdx = null
            i += 2
          } else if (i + 4 < codes.size && codes[i + 1] == 2) {
            curFgRgb = Color(codes[i + 2].coerceIn(0, 255), codes[i + 3].coerceIn(0, 255), codes[i + 4].coerceIn(0, 255))
            curFgIdx = null
            i += 4
          }
        }
        48 -> {
          if (i + 2 < codes.size && codes[i + 1] == 5) {
            curBgRgb = xterm256Color(codes[i + 2])
            curBgIdx = null
            i += 2
          } else if (i + 4 < codes.size && codes[i + 1] == 2) {
            curBgRgb = Color(codes[i + 2].coerceIn(0, 255), codes[i + 3].coerceIn(0, 255), codes[i + 4].coerceIn(0, 255))
            curBgIdx = null
            i += 4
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
  fun toPlainText(): String = lines.joinToString("\n") { row ->
    buildString { row.forEach { append(it.ch) } }
  }

  @Synchronized
  fun toAnnotatedString(tokens: TitanDesignTokens): AnnotatedString {
    val builder = AnnotatedString.Builder()
    val palette = listOf(
      tokens.ansiBlack,
      tokens.ansiRed,
      tokens.ansiGreen,
      tokens.ansiYellow,
      tokens.ansiBlue,
      tokens.ansiMagenta,
      tokens.ansiCyan,
      tokens.ansiWhite,
      tokens.ansiBrightBlack,
      tokens.ansiBrightRed,
      tokens.ansiBrightGreen,
      tokens.ansiBrightYellow,
      tokens.ansiBrightBlue,
      tokens.ansiBrightMagenta,
      tokens.ansiBrightCyan,
      tokens.ansiBrightWhite,
    )

    lines.forEachIndexed { rowIdx, row ->
      if (rowIdx > 0) builder.append('\n')
      var runStart = builder.length
      var runFg: Color = tokens.fg
      var runBg: Color = Color.Unspecified
      var runBold = false
      var runUnderline = false

      fun flushRun() {
        val end = builder.length
        if (end > runStart && (runFg != tokens.fg || runBg != Color.Unspecified || runBold || runUnderline)) {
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
        val cellFg = cell.fgRgb ?: cell.fgIdx?.let { palette.getOrNull(it) } ?: tokens.fg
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
    }
    return builder.toAnnotatedString()
  }

  private fun xterm256Color(index: Int): Color {
    val c = index.coerceIn(0, 255)
    if (c < 16) {
      val base = listOf(
        0x000000, 0xCD3131, 0x0DBC79, 0xE5E510, 0x2472C8, 0xBC3FBC, 0x11A8CD, 0xE5E5E5,
        0x666666, 0xF14C4C, 0x23D18B, 0xF5F543, 0x3B8EEA, 0xD670D6, 0x29B8DB, 0xFFFFFF,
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
