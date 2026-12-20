package com.example.projects

enum class ProjectTemplate(val id: String, val label: String, val emoji: String, val description: String) {
  BLANK("blank", "Blank Project", "📄", "Starts with 0 files — create only what you want"),
  NODE_STARTER("node", "Node.js", "🟩", "Starter package.json + index.mjs"),
  WEB_STARTER("web", "HTML / CSS / JS", "🌐", "Responsive index.html + app.js + styles.css"),
  PYTHON_STARTER("python", "Python", "🐍", "Starter main.py script"),
  MARKDOWN_NOTES("markdown", "Markdown Notes", "📝", "Starter README.md document"),
}

enum class ProjectSortOrder(val label: String) {
  LAST_OPENED("Last opened"),
  CREATED("Created"),
  NAME("Name"),
}

data class ProjectMeta(
  val id: String,
  val name: String,
  val iconEmoji: String = "⚡",
  val colorHex: Long = 0xFF007ACC,
  val createdAt: Long = System.currentTimeMillis(),
  val lastOpenedAt: Long = System.currentTimeMillis(),
  val gitBranch: String = "main",
  val expandedDirs: Set<String> = emptySet(),
  val envVars: Map<String, String> = emptyMap(),
  val isLinkedFolder: Boolean = false,
  val linkedHostPath: String? = null,
)

data class ProjectSummary(
  val meta: ProjectMeta,
  val fileCount: Int,
  val totalSizeBytes: Long,
  val topLanguages: List<String>,
)

data class ZipImportConflict(
  val path: String,
  val contentBytes: ByteArray,
)

data class ZipImportReport(
  val project: ProjectMeta,
  val importedCount: Int,
  val skippedCount: Int,
  val totalBytes: Long,
  val conflictsFound: List<String> = emptyList(),
)

data class SafImportReport(
  val project: ProjectMeta,
  val importedCount: Int,
  val skippedCount: Int,
  val totalBytes: Long,
  val skippedReasons: List<String> = emptyList(),
)
