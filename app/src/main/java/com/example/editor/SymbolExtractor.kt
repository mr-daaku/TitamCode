package com.example.editor

import com.example.fs.CodeLanguage

data class DocumentSymbol(
  val name: String,
  val kind: String,
  val line: Int,
)

object SymbolExtractor {
  private val jsFuncRegex = Regex("(?:export\\s+)?(?:async\\s+)?(?:function\\s+([A-Za-z_$][A-Za-z0-9_$]*)|(?:const|let)\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s*=|class\\s+([A-Za-z_$][A-Za-z0-9_$]*)|interface\\s+([A-Za-z_$][A-Za-z0-9_$]*)|type\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s*=)")
  private val ktFuncRegex = Regex("(?:fun\\s+([A-Za-z_][A-Za-z0-9_]*)|class\\s+([A-Za-z_][A-Za-z0-9_]*)|object\\s+([A-Za-z_][A-Za-z0-9_]*))")
  private val pyFuncRegex = Regex("^(?:def\\s+([A-Za-z_][A-Za-z0-9_]*)|class\\s+([A-Za-z_][A-Za-z0-9_]*)|([A-Z][A-Z0-9_]{2,})\\s*=)")
  private val mdHeadingRegex = Regex("^(#{1,4})\\s+(.+)$")
  private val cssSelectorRegex = Regex("^\\s*([.#]?[A-Za-z_][A-Za-z0-9_\\-]*)\\s*\\{")
  private val dotenvKeyRegex = Regex("^\\s*(?:export\\s+)?([A-Za-z_][A-Za-z0-9_.]*)\\s*=")
  private val jsonTopKeyRegex = Regex("^\\s{2}\"([A-Za-z0-9_$.-]+)\"\\s*:")
  private val htmlSectionRegex = Regex("<(main|section|header|footer|form|nav|button)\\b[^>]*(?:id=[\"']([^\"']+)[\"'])?", RegexOption.IGNORE_CASE)

  fun extract(content: String, language: CodeLanguage): List<DocumentSymbol> {
    val symbols = mutableListOf<DocumentSymbol>()
    content.lineSequence().forEachIndexed { idx, line ->
      val lineNum = idx + 1
      when (language) {
        CodeLanguage.JAVASCRIPT, CodeLanguage.TYPESCRIPT, CodeLanguage.REACT_JSX, CodeLanguage.REACT_TSX -> {
          jsFuncRegex.find(line)?.let { m ->
            val name = m.groups[1]?.value ?: m.groups[2]?.value ?: m.groups[3]?.value ?: m.groups[4]?.value ?: m.groups[5]?.value ?: return@let
            val kind = when {
              m.groups[3] != null -> "class"
              m.groups[4] != null || m.groups[5] != null -> "type"
              m.groups[2] != null -> "const"
              else -> "fn"
            }
            symbols.add(DocumentSymbol(name, kind, lineNum))
          }
        }
        CodeLanguage.KOTLIN -> {
          ktFuncRegex.find(line)?.let { m ->
            val name = m.groups[1]?.value ?: m.groups[2]?.value ?: m.groups[3]?.value ?: return@let
            val kind = if (m.groups[1] != null) "fun" else "type"
            symbols.add(DocumentSymbol(name, kind, lineNum))
          }
        }
        CodeLanguage.PYTHON -> {
          pyFuncRegex.find(line)?.let { m ->
            val name = m.groups[1]?.value ?: m.groups[2]?.value ?: m.groups[3]?.value ?: return@let
            val kind = when {
              m.groups[1] != null -> "def"
              m.groups[2] != null -> "class"
              else -> "const"
            }
            symbols.add(DocumentSymbol(name, kind, lineNum))
          }
        }
        CodeLanguage.MARKDOWN -> {
          mdHeadingRegex.find(line)?.let { m ->
            symbols.add(DocumentSymbol(m.groupValues[2].trim(), m.groupValues[1], lineNum))
          }
        }
        CodeLanguage.CSS -> {
          cssSelectorRegex.find(line)?.let { m ->
            symbols.add(DocumentSymbol(m.groupValues[1], "css", lineNum))
          }
        }
        CodeLanguage.DOTENV -> {
          // Security: extract variable NAMES ONLY, never values!
          val trimmed = line.trimStart()
          if (!trimmed.startsWith("#")) {
            dotenvKeyRegex.find(line)?.let { m ->
              symbols.add(DocumentSymbol(m.groupValues[1], "env", lineNum))
            }
          }
        }
        CodeLanguage.JSON -> {
          jsonTopKeyRegex.find(line)?.let { m ->
            symbols.add(DocumentSymbol(m.groupValues[1], "key", lineNum))
          }
        }
        CodeLanguage.HTML -> {
          htmlSectionRegex.find(line)?.let { m ->
            val tag = m.groupValues[1].lowercase()
            val id = m.groupValues[2]
            val label = if (id.isNotBlank()) "<$tag#$id>" else "<$tag>"
            symbols.add(DocumentSymbol(label, "tag", lineNum))
          }
        }
        else -> Unit
      }
    }
    return symbols.take(60)
  }
}
