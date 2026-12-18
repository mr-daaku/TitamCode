package com.example.fs

data class FsNode(
  val path: String,
  val name: String,
  val isDirectory: Boolean,
  val sizeBytes: Long,
  val lastModified: Long,
  val depth: Int = 0,
  val gitStatus: String? = null, // "M", "A", "U", "D"
  val isGitIgnored: Boolean = false,
) {
  val language: CodeLanguage
    get() = if (isDirectory) CodeLanguage.PLAIN else FileTypeCatalog.resolveFile(name).language

  val fileMeta: FileTypeMeta
    get() = FileTypeCatalog.resolveFile(name)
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
  val maskEnvValues: Boolean = true,
) {
  val isDirty: Boolean get() = content != savedContent
  val language: CodeLanguage get() = CodeLanguage.fromFileName(name)
  val isDotenv: Boolean get() = FileTypeCatalog.resolveFile(name).isEnvFile
}
