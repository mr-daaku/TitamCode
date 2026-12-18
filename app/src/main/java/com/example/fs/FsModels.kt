package com.example.fs

enum class CodeLanguage(val displayName: String, val badge: String) {
  JAVASCRIPT("JavaScript", "JS"),
  TYPESCRIPT("TypeScript", "TS"),
  KOTLIN("Kotlin", "KT"),
  PYTHON("Python", "PY"),
  HTML("HTML", "HTML"),
  CSS("CSS", "CSS"),
  JSON("JSON", "JSON"),
  MARKDOWN("Markdown", "MD"),
  SHELL("Shell", "SH"),
  PLAIN("Plain Text", "TXT");

  companion object {
    fun fromFileName(name: String): CodeLanguage {
      val ext = name.substringAfterLast('.', "").lowercase()
      return when (ext) {
        "js", "mjs", "cjs", "jsx" -> JAVASCRIPT
        "ts", "tsx" -> TYPESCRIPT
        "kt", "kts" -> KOTLIN
        "py" -> PYTHON
        "html", "htm" -> HTML
        "css", "scss" -> CSS
        "json" -> JSON
        "md", "markdown" -> MARKDOWN
        "sh", "bash", "zsh" -> SHELL
        else -> PLAIN
      }
    }
  }
}

data class FsNode(
  val path: String,
  val name: String,
  val isDirectory: Boolean,
  val sizeBytes: Long,
  val lastModified: Long,
  val depth: Int = 0,
) {
  val language: CodeLanguage
    get() = if (isDirectory) CodeLanguage.PLAIN else CodeLanguage.fromFileName(name)
}

data class EditorTab(
  val path: String,
  val name: String,
  val content: String,
  val savedContent: String,
  val cursorIndex: Int = 0,
  val selectionEnd: Int = 0,
  val undoStack: List<String> = emptyList(),
  val redoStack: List<String> = emptyList(),
  val foldedLines: Set<Int> = emptySet(),
) {
  val isDirty: Boolean get() = content != savedContent
  val language: CodeLanguage get() = CodeLanguage.fromFileName(name)
}
