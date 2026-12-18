package com.example.editor

import com.example.fs.CodeLanguage

data class DocumentSymbol(
  val name: String,
  val kind: String,
  val line: Int,
)

object SymbolExtractor {
  private val jsFuncRegex = Regex("(?:function\\s+([A-Za-z_$][A-Za-z0-9_$]*)|const\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s*=\\s*(?:async\\s*)?\\([^)]*\\)\\s*=>|class\\s+([A-Za-z_$][A-Za-z0-9_$]*))")
  private val ktFuncRegex = Regex("(?:fun\\s+([A-Za-z_][A-Za-z0-9_]*)|class\\s+([A-Za-z_][A-Za-z0-9_]*)|object\\s+([A-Za-z_][A-Za-z0-9_]*))")
  private val pyFuncRegex = Regex("(?:def\\s+([A-Za-z_][A-Za-z0-9_]*)|class\\s+([A-Za-z_][A-Za-z0-9_]*))")
  private val mdHeadingRegex = Regex("^(#{1,4})\\s+(.+)$")
  private val cssSelectorRegex = Regex("^\\s*([.#]?[A-Za-z_][A-Za-z0-9_\\-]*)\\s*\\{")

  fun extract(content: String, language: CodeLanguage): List<DocumentSymbol> {
    val symbols = mutableListOf<DocumentSymbol>()
    content.lineSequence().forEachIndexed { idx, line ->
      val lineNum = idx + 1
      when (language) {
        CodeLanguage.JAVASCRIPT, CodeLanguage.TYPESCRIPT -> {
          jsFuncRegex.find(line)?.let { m ->
            val name = m.groups[1]?.value ?: m.groups[2]?.value ?: m.groups[3]?.value ?: return@let
            val kind = if (m.groups[3] != null) "class" else "fn"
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
            val name = m.groups[1]?.value ?: m.groups[2]?.value ?: return@let
            val kind = if (m.groups[1] != null) "def" else "class"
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
        else -> Unit
      }
    }
    return symbols
  }
}
