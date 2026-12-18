package com.example.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.example.fs.CodeLanguage
import com.example.ui.theme.TitanDesignTokens

object SyntaxHighlighter {

  private val jsKeywords = setOf(
    "const", "let", "var", "function", "class", "extends", "new", "this", "super",
    "typeof", "instanceof", "in", "of", "async", "void", "delete", "export", "import", "from", "as",
    "interface", "type", "enum", "implements", "public", "private", "protected", "readonly",
  )
  private val jsControls = setOf(
    "if", "else", "for", "while", "do", "switch", "case", "default", "break",
    "continue", "return", "try", "catch", "finally", "throw", "await", "yield",
  )
  private val jsConstants = setOf("true", "false", "null", "undefined", "NaN", "Infinity", "console", "window", "document")

  private val ktKeywords = setOf(
    "val", "var", "fun", "class", "object", "interface", "data", "sealed", "enum", "package", "import",
    "override", "private", "public", "internal", "protected", "suspend", "inline", "companion", "lateinit",
    "open", "abstract", "by", "in", "out", "is", "as", "this", "super", "typealias",
  )
  private val ktControls = setOf(
    "if", "else", "when", "for", "while", "do", "return", "break", "continue", "try", "catch", "finally", "throw",
  )
  private val ktConstants = setOf("true", "false", "null", "Unit", "Any", "Nothing", "println", "print")

  private val pyKeywords = setOf(
    "def", "class", "import", "from", "as", "lambda", "global", "nonlocal", "async", "in", "is", "not", "and", "or",
  )
  private val pyControls = setOf(
    "if", "elif", "else", "for", "while", "break", "continue", "return", "yield", "try", "except", "finally",
    "raise", "with", "pass", "await",
  )
  private val pyConstants = setOf("True", "False", "None", "self", "cls", "print", "len", "range", "str", "int", "float", "list", "dict")

  private val sqlKeywords = setOf(
    "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE",
    "CREATE", "TABLE", "DROP", "ALTER", "JOIN", "LEFT", "RIGHT", "INNER", "ON", "GROUP", "BY",
    "ORDER", "LIMIT", "PRIMARY", "KEY", "INTEGER", "TEXT", "REAL", "NOT", "NULL", "AS",
  )

  private val cssProperties = setOf(
    "margin", "padding", "display", "place-items", "background", "color", "font-family", "font-size",
    "font-weight", "border", "border-radius", "width", "height", "min-height", "max-width", "position",
    "top", "left", "right", "bottom", "flex", "grid", "gap", "align-items", "justify-content",
  )

  fun highlight(
    text: String,
    language: CodeLanguage,
    tokens: TitanDesignTokens,
    findQuery: String = "",
    findRegex: Boolean = false,
    findCaseSensitive: Boolean = false,
    activeMatchIndex: Int = -1,
    activeBracketOffsets: Set<Int> = emptySet(),
    maskEnvValues: Boolean = false,
  ): AnnotatedString {
    if (text.isEmpty()) return AnnotatedString("")

    val displayText = if (language == CodeLanguage.DOTENV && maskEnvValues) {
      maskDotenvTextSameLength(text)
    } else {
      text
    }

    val builder = AnnotatedString.Builder(displayText)

    if (displayText.length <= 120_000) {
      when (language) {
        CodeLanguage.JAVASCRIPT, CodeLanguage.TYPESCRIPT, CodeLanguage.REACT_JSX, CodeLanguage.REACT_TSX ->
          highlightCStyle(builder, displayText, jsKeywords, jsControls, jsConstants, tokens)
        CodeLanguage.KOTLIN, CodeLanguage.JAVA, CodeLanguage.GO, CodeLanguage.RUST, CodeLanguage.CPP ->
          highlightCStyle(builder, displayText, ktKeywords, ktControls, ktConstants, tokens)
        CodeLanguage.PYTHON, CodeLanguage.SHELL, CodeLanguage.RUBY, CodeLanguage.LUA, CodeLanguage.PHP, CodeLanguage.DOCKER, CodeLanguage.GIT_IGNORE ->
          highlightPythonStyle(builder, displayText, pyKeywords, pyControls, pyConstants, tokens)
        CodeLanguage.HTML -> highlightHtml(builder, displayText, tokens)
        CodeLanguage.CSS -> highlightCss(builder, displayText, tokens)
        CodeLanguage.JSON -> highlightJson(builder, displayText, tokens)
        CodeLanguage.MARKDOWN -> highlightMarkdown(builder, displayText, tokens)
        CodeLanguage.DOTENV -> highlightDotenv(builder, displayText, tokens)
        CodeLanguage.YAML, CodeLanguage.TOML -> highlightKeyValueConfig(builder, displayText, tokens)
        CodeLanguage.SQL -> highlightSql(builder, displayText, tokens)
        CodeLanguage.PLAIN -> Unit
      }
      if (language != CodeLanguage.DOTENV) {
        highlightRainbowBrackets(builder, displayText, tokens, activeBracketOffsets)
      }
    }

    if (findQuery.isNotEmpty()) {
      highlightFindMatches(builder, text, findQuery, findRegex, findCaseSensitive, activeMatchIndex, tokens)
    }

    return builder.toAnnotatedString()
  }

  /**
   * Masks `.env` values after `=` using `•` while keeping exact string length so OffsetMapping.Identity remains 1:1.
   */
  fun maskDotenvTextSameLength(text: String): String {
    val lines = text.split('\n')
    return lines.joinToString("\n") { line ->
      val trimmed = line.trimStart()
      if (trimmed.isEmpty() || trimmed.startsWith("#")) {
        line
      } else {
        val eq = line.indexOf('=')
        if (eq > 0 && eq < line.length - 1) {
          val prefix = line.substring(0, eq + 1)
          val valuePart = line.substring(eq + 1)
          val maskedVal = valuePart.map { ch ->
            if (ch == ' ' || ch == '\t' || ch == '"' || ch == '\'') ch else '•'
          }.joinToString("")
          prefix + maskedVal
        } else {
          line
        }
      }
    }
  }

  private fun highlightDotenv(builder: AnnotatedString.Builder, text: String, tokens: TitanDesignTokens) {
    var offset = 0
    for (line in text.split('\n')) {
      val lineEnd = offset + line.length
      val trimmed = line.trimStart()
      when {
        trimmed.startsWith("#") -> {
          builder.addStyle(SpanStyle(color = tokens.tokComment, fontStyle = FontStyle.Italic), offset, lineEnd)
        }
        line.contains('=') -> {
          val eq = line.indexOf('=')
          builder.addStyle(SpanStyle(color = tokens.tokVariable, fontWeight = FontWeight.Medium), offset, offset + eq)
          builder.addStyle(SpanStyle(color = tokens.fgMuted), offset + eq, offset + eq + 1)
          if (eq + 1 < line.length) {
            builder.addStyle(SpanStyle(color = tokens.tokString), offset + eq + 1, lineEnd)
            Regex("\\$\\{[A-Za-z0-9_]+}").findAll(line, eq + 1).forEach { m ->
              builder.addStyle(SpanStyle(color = tokens.tokConstant), offset + m.range.first, offset + m.range.last + 1)
            }
          }
        }
      }
      offset = lineEnd + 1
    }
  }

  private fun highlightKeyValueConfig(builder: AnnotatedString.Builder, text: String, tokens: TitanDesignTokens) {
    Regex("(?m)#.*$").findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokComment, fontStyle = FontStyle.Italic), m.range.first, m.range.last + 1)
    }
    Regex("(?m)^\\s*([A-Za-z0-9_.-]+)\\s*[:=]").findAll(text).forEach { m ->
      val g = m.groups[1] ?: return@forEach
      builder.addStyle(SpanStyle(color = tokens.tokVariable), g.range.first, g.range.last + 1)
    }
    Regex("\"[^\"]*\"|'[^']*'").findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokString), m.range.first, m.range.last + 1)
    }
  }

  private fun highlightSql(builder: AnnotatedString.Builder, text: String, tokens: TitanDesignTokens) {
    Regex("--.*$", RegexOption.MULTILINE).findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokComment, fontStyle = FontStyle.Italic), m.range.first, m.range.last + 1)
    }
    Regex("'[^']*'").findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokString), m.range.first, m.range.last + 1)
    }
    Regex("\\b[A-Za-z_]+\\b").findAll(text).forEach { m ->
      if (m.value.uppercase() in sqlKeywords) {
        builder.addStyle(SpanStyle(color = tokens.tokKeyword, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
      }
    }
  }

  private fun highlightCStyle(
    builder: AnnotatedString.Builder,
    text: String,
    keywords: Set<String>,
    controls: Set<String>,
    constants: Set<String>,
    tokens: TitanDesignTokens,
  ) {
    val n = text.length
    var i = 0
    while (i < n) {
      val c = text[i]
      if (c == '/' && i + 1 < n && text[i + 1] == '/') {
        val end = text.indexOf('\n', i).let { if (it == -1) n else it }
        builder.addStyle(SpanStyle(color = tokens.tokComment, fontStyle = FontStyle.Italic), i, end)
        i = end
        continue
      }
      if (c == '/' && i + 1 < n && text[i + 1] == '*') {
        val close = text.indexOf("*/", i + 2)
        val end = if (close == -1) n else close + 2
        builder.addStyle(SpanStyle(color = tokens.tokComment, fontStyle = FontStyle.Italic), i, end)
        i = end
        continue
      }
      if (c == '"' || c == '\'' || c == '`') {
        val quote = c
        var j = i + 1
        while (j < n) {
          if (text[j] == '\\' && j + 1 < n) {
            j += 2
            continue
          }
          if (text[j] == quote) {
            j++
            break
          }
          if (quote != '`' && text[j] == '\n') break
          j++
        }
        builder.addStyle(SpanStyle(color = tokens.tokString), i, j)
        i = j
        continue
      }
      if (c.isDigit() && (i == 0 || !text[i - 1].isLetterOrDigit())) {
        var j = i + 1
        while (j < n && (text[j].isLetterOrDigit() || text[j] == '.' || text[j] == '_')) j++
        builder.addStyle(SpanStyle(color = tokens.tokNumber), i, j)
        i = j
        continue
      }
      if (c.isLetter() || c == '_' || c == '$') {
        var j = i + 1
        while (j < n && (text[j].isLetterOrDigit() || text[j] == '_' || text[j] == '$')) j++
        val word = text.substring(i, j)
        val nextNonSpace = skipSpaces(text, j)
        val color: Color = when {
          word in controls -> tokens.tokControl
          word in keywords -> tokens.tokKeyword
          word in constants -> tokens.tokConstant
          nextNonSpace < n && text[nextNonSpace] == '(' -> tokens.tokFunction
          word.first().isUpperCase() -> tokens.tokType
          else -> tokens.tokVariable
        }
        builder.addStyle(SpanStyle(color = color), i, j)
        i = j
        continue
      }
      if (c == '@' && i + 1 < n && text[i + 1].isLetter()) {
        var j = i + 1
        while (j < n && (text[j].isLetterOrDigit() || text[j] == '_')) j++
        builder.addStyle(SpanStyle(color = tokens.tokType), i, j)
        i = j
        continue
      }
      i++
    }
  }

  private fun highlightPythonStyle(
    builder: AnnotatedString.Builder,
    text: String,
    keywords: Set<String>,
    controls: Set<String>,
    constants: Set<String>,
    tokens: TitanDesignTokens,
  ) {
    val n = text.length
    var i = 0
    while (i < n) {
      val c = text[i]
      if (c == '#') {
        val end = text.indexOf('\n', i).let { if (it == -1) n else it }
        builder.addStyle(SpanStyle(color = tokens.tokComment, fontStyle = FontStyle.Italic), i, end)
        i = end
        continue
      }
      if (c == '"' || c == '\'') {
        val isTriple = i + 2 < n && text[i + 1] == c && text[i + 2] == c
        var j = if (isTriple) i + 3 else i + 1
        while (j < n) {
          if (text[j] == '\\' && j + 1 < n) {
            j += 2
            continue
          }
          if (isTriple) {
            if (j + 2 < n && text[j] == c && text[j + 1] == c && text[j + 2] == c) {
              j += 3
              break
            }
          } else if (text[j] == c || text[j] == '\n') {
            if (text[j] == c) j++
            break
          }
          j++
        }
        builder.addStyle(SpanStyle(color = tokens.tokString), i, j)
        i = j
        continue
      }
      if (c == '@' && (i == 0 || text[i - 1] == '\n')) {
        val end = text.indexOf('\n', i).let { if (it == -1) n else it }
        builder.addStyle(SpanStyle(color = tokens.tokType), i, end)
        i = end
        continue
      }
      if (c.isDigit() && (i == 0 || !text[i - 1].isLetterOrDigit())) {
        var j = i + 1
        while (j < n && (text[j].isLetterOrDigit() || text[j] == '.' || text[j] == '_')) j++
        builder.addStyle(SpanStyle(color = tokens.tokNumber), i, j)
        i = j
        continue
      }
      if (c.isLetter() || c == '_') {
        var j = i + 1
        while (j < n && (text[j].isLetterOrDigit() || text[j] == '_')) j++
        val word = text.substring(i, j)
        val nextNonSpace = skipSpaces(text, j)
        val color = when {
          word in controls -> tokens.tokControl
          word in keywords -> tokens.tokKeyword
          word in constants -> tokens.tokConstant
          nextNonSpace < n && text[nextNonSpace] == '(' -> tokens.tokFunction
          word.first().isUpperCase() -> tokens.tokType
          else -> tokens.tokVariable
        }
        builder.addStyle(SpanStyle(color = color), i, j)
        i = j
        continue
      }
      i++
    }
  }

  private fun highlightHtml(builder: AnnotatedString.Builder, text: String, tokens: TitanDesignTokens) {
    val commentRegex = Regex("<!--[\\s\\S]*?-->")
    val tagRegex = Regex("</?([A-Za-z][A-Za-z0-9-]*)")
    val attrRegex = Regex("\\s([A-Za-z_:][A-Za-z0-9_.:-]*)\\s*=")
    val strRegex = Regex("\"[^\"]*\"|'[^']*'")

    strRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokString), m.range.first, m.range.last + 1)
    }
    attrRegex.findAll(text).forEach { m ->
      val g = m.groups[1] ?: return@forEach
      builder.addStyle(SpanStyle(color = tokens.tokAttribute), g.range.first, g.range.last + 1)
    }
    tagRegex.findAll(text).forEach { m ->
      val g = m.groups[1] ?: return@forEach
      builder.addStyle(SpanStyle(color = tokens.tokTag, fontWeight = FontWeight.Medium), g.range.first, g.range.last + 1)
    }
    commentRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokComment, fontStyle = FontStyle.Italic), m.range.first, m.range.last + 1)
    }
  }

  private fun highlightCss(builder: AnnotatedString.Builder, text: String, tokens: TitanDesignTokens) {
    val commentRegex = Regex("/\\*[\\s\\S]*?\\*/")
    val selectorRegex = Regex("(?m)^\\s*([.#]?[A-Za-z_][A-Za-z0-9_\\-:\\s,.*>+~]*)\\s*\\{")
    val propRegex = Regex("([a-z-]+|\\-\\-[a-z0-9-]+)\\s*:")
    val hexOrNumRegex = Regex("#[0-9a-fA-F]{3,8}\\b|\\b\\d+(?:\\.\\d+)?(?:px|rem|em|vh|vw|%|s|ms)?\\b")
    val strRegex = Regex("\"[^\"]*\"|'[^']*'")

    selectorRegex.findAll(text).forEach { m ->
      val g = m.groups[1] ?: return@forEach
      builder.addStyle(SpanStyle(color = tokens.tokFunction), g.range.first, g.range.last + 1)
    }
    propRegex.findAll(text).forEach { m ->
      val g = m.groups[1] ?: return@forEach
      val col = if (g.value in cssProperties || g.value.startsWith("--")) tokens.tokVariable else tokens.tokAttribute
      builder.addStyle(SpanStyle(color = col), g.range.first, g.range.last + 1)
    }
    hexOrNumRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokNumber), m.range.first, m.range.last + 1)
    }
    strRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokString), m.range.first, m.range.last + 1)
    }
    commentRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokComment, fontStyle = FontStyle.Italic), m.range.first, m.range.last + 1)
    }
  }

  private fun highlightJson(builder: AnnotatedString.Builder, text: String, tokens: TitanDesignTokens) {
    val keyRegex = Regex("\"([^\"\\\\]|\\\\.)*\"\\s*(?=:)")
    val stringValRegex = Regex(":\\s*(\"([^\"\\\\]|\\\\.)*\")")
    val literalRegex = Regex("\\b(true|false|null)\\b")
    val numberRegex = Regex("-?\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?\\b")

    numberRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokNumber), m.range.first, m.range.last + 1)
    }
    literalRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokKeyword), m.range.first, m.range.last + 1)
    }
    stringValRegex.findAll(text).forEach { m ->
      val g = m.groups[1] ?: return@forEach
      builder.addStyle(SpanStyle(color = tokens.tokString), g.range.first, g.range.last + 1)
    }
    keyRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokVariable), m.range.first, m.range.last + 1)
    }
  }

  private fun highlightMarkdown(builder: AnnotatedString.Builder, text: String, tokens: TitanDesignTokens) {
    val headingRegex = Regex("(?m)^#{1,6}\\s+.*$")
    val codeRegex = Regex("`[^`]+`")
    val boldRegex = Regex("\\*\\*[^*]+\\*\\*")
    val bulletRegex = Regex("(?m)^\\s*[-*+]\\s+")

    headingRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokKeyword, fontWeight = FontWeight.Bold), m.range.first, m.range.last + 1)
    }
    boldRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokConstant, fontWeight = FontWeight.Bold), m.range.first, m.range.last + 1)
    }
    codeRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokString), m.range.first, m.range.last + 1)
    }
    bulletRegex.findAll(text).forEach { m ->
      builder.addStyle(SpanStyle(color = tokens.tokControl, fontWeight = FontWeight.Bold), m.range.first, m.range.last + 1)
    }
  }

  private fun highlightRainbowBrackets(
    builder: AnnotatedString.Builder,
    text: String,
    tokens: TitanDesignTokens,
    activeBracketOffsets: Set<Int>,
  ) {
    val colors = listOf(tokens.tokBracket1, tokens.tokBracket2, tokens.tokBracket3)
    var depth = 0
    for (i in text.indices) {
      when (text[i]) {
        '(', '[', '{' -> {
          val color = colors[depth % colors.size]
          builder.addStyle(
            SpanStyle(color = color, fontWeight = if (i in activeBracketOffsets) FontWeight.Bold else null),
            i,
            i + 1,
          )
          depth++
        }
        ')', ']', '}' -> {
          if (depth > 0) depth--
          val color = colors[depth % colors.size]
          builder.addStyle(
            SpanStyle(color = color, fontWeight = if (i in activeBracketOffsets) FontWeight.Bold else null),
            i,
            i + 1,
          )
        }
      }
    }
  }

  private fun highlightFindMatches(
    builder: AnnotatedString.Builder,
    text: String,
    query: String,
    isRegex: Boolean,
    caseSensitive: Boolean,
    activeIndex: Int,
    tokens: TitanDesignTokens,
  ) {
    val matches = findMatchRanges(text, query, isRegex, caseSensitive)
    matches.forEachIndexed { index, range ->
      val bg = if (index == activeIndex) tokens.bgFindMatchActive else tokens.bgFindMatch
      builder.addStyle(SpanStyle(background = bg), range.first, range.last + 1)
    }
  }

  fun findMatchRanges(
    text: String,
    query: String,
    isRegex: Boolean,
    caseSensitive: Boolean,
  ): List<IntRange> {
    if (query.isEmpty() || text.isEmpty()) return emptyList()
    return try {
      val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
      val regex = if (isRegex) Regex(query, options) else Regex(Regex.escape(query), options)
      regex.findAll(text).take(1000).map { it.range }.toList()
    } catch (_: Exception) {
      emptyList()
    }
  }

  fun findMatchingBracketPair(text: String, cursor: Int): Set<Int> {
    if (text.isEmpty()) return emptySet()
    val candidates = listOfNotNull(
      cursor.takeIf { it in text.indices },
      (cursor - 1).takeIf { it in text.indices },
    )
    for (pos in candidates) {
      val ch = text[pos]
      val match = when (ch) {
        '(' -> scanForward(text, pos, '(', ')')
        '[' -> scanForward(text, pos, '[', ']')
        '{' -> scanForward(text, pos, '{', '}')
        ')' -> scanBackward(text, pos, '(', ')')
        ']' -> scanBackward(text, pos, '[', ']')
        '}' -> scanBackward(text, pos, '{', '}')
        else -> null
      }
      if (match != null) return setOf(pos, match)
    }
    return emptySet()
  }

  private fun scanForward(text: String, start: Int, open: Char, close: Char): Int? {
    var depth = 0
    for (i in start until text.length) {
      if (text[i] == open) depth++
      else if (text[i] == close) {
        depth--
        if (depth == 0) return i
      }
    }
    return null
  }

  private fun scanBackward(text: String, start: Int, open: Char, close: Char): Int? {
    var depth = 0
    for (i in start downTo 0) {
      if (text[i] == close) depth++
      else if (text[i] == open) {
        depth--
        if (depth == 0) return i
      }
    }
    return null
  }

  private fun skipSpaces(text: String, start: Int): Int {
    var idx = start
    while (idx < text.length && (text[idx] == ' ' || text[idx] == '\t')) idx++
    return idx
  }
}
