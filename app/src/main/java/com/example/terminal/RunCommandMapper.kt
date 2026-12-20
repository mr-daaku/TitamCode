package com.example.terminal

import com.example.runtime.ProotCommandBuilder

/**
 * Single run mechanism for TitanCode v0.2.0 (Section 6.5, T19, T20):
 * Maps file extensions to real terminal commands typed into the visible "Run" session.
 */
data class RunResolution(
  val command: String? = null,
  val requiredLanguageId: String? = null,
  val previewType: PreviewType = PreviewType.NONE,
  val unsupportedMessage: String? = null,
)

enum class PreviewType {
  NONE,
  HTML,
  MARKDOWN,
}

object RunCommandMapper {

  private val defaultTemplates = mapOf(
    "js" to "node {file}",
    "mjs" to "node {file}",
    "cjs" to "node {file}",
    "ts" to "node {file}",
    "py" to "python3 {file}",
    "sh" to "bash {file}",
    "ps1" to "pwsh -File {file}",
    "rb" to "ruby {file}",
    "php" to "php {file}",
    "lua" to "lua {file}",
    "go" to "go run {file}",
    "rs" to "rustc {file} -o /tmp/titan_bin && /tmp/titan_bin",
    "java" to "java {file}",
    "c" to "gcc {file} -o /tmp/titan_bin && /tmp/titan_bin",
    "cpp" to "g++ {file} -o /tmp/titan_bin && /tmp/titan_bin",
    "sql" to "sqlite3 :memory: < {file}",
  )

  private val langByExt = mapOf(
    "js" to "nodejs", "mjs" to "nodejs", "cjs" to "nodejs", "ts" to "nodejs",
    "py" to "python3",
    "sh" to "bash",
    "ps1" to "pwsh",
    "rb" to "ruby",
    "php" to "php",
    "lua" to "lua",
    "go" to "go",
    "rs" to "rust",
    "java" to "java",
    "c" to "build-essential",
    "cpp" to "build-essential",
    "sql" to "sqlite",
  )

  fun resolve(
    relativePath: String,
    customMappings: Map<String, String> = emptyMap(),
  ): RunResolution {
    val ext = relativePath.substringAfterLast('.', "").lowercase()
    return when (ext) {
      "html", "htm" -> RunResolution(previewType = PreviewType.HTML)
      "md", "markdown" -> RunResolution(previewType = PreviewType.MARKDOWN)
      "ipynb" -> RunResolution(unsupportedMessage = "Jupyter notebooks (.ipynb) are not supported yet. Convert to .py and tap Run.")
      else -> {
        val template = customMappings[ext]?.takeIf { it.isNotBlank() } ?: defaultTemplates[ext]
        if (template == null) {
          RunResolution(unsupportedMessage = "No run command configured for .$ext files. Edit Settings → Run.")
        } else {
          val quotedFile = ProotCommandBuilder.posixQuote(relativePath)
          val cmd = template.replace("{file}", quotedFile)
          RunResolution(command = cmd, requiredLanguageId = langByExt[ext])
        }
      }
    }
  }

  /**
   * Detects URLs and `http://localhost:<port>` dev servers in terminal output (Section 6.2 & 6.5, T18).
   */
  private val urlRegex = Regex("""https?://[^\s"'<>)\]]+""")
  private val localhostPortRegex = Regex("""https?://(?:localhost|127\.0\.0\.1):(\d{2,5})(?:/[^\s"'<>)\]]*)?""")
  private val fileLineColRegex = Regex("""([A-Za-z0-9_./-]+\.[A-Za-z0-9]{1,8}):(\d+)(?::(\d+))?""")

  data class DetectedOutputLink(
    val text: String,
    val isUrl: Boolean,
    val isLocalhostServer: Boolean = false,
    val filePath: String? = null,
    val line: Int? = null,
    val column: Int? = null,
  )

  fun extractLinks(text: String): List<DetectedOutputLink> {
    val out = mutableListOf<DetectedOutputLink>()
    val seen = mutableSetOf<String>()
    urlRegex.findAll(text).forEach { m ->
      val url = m.value.trimEnd('.', ',', ';')
      if (seen.add(url)) {
        out.add(
          DetectedOutputLink(
            text = url,
            isUrl = true,
            isLocalhostServer = localhostPortRegex.containsMatchIn(url),
          )
        )
      }
    }
    fileLineColRegex.findAll(text).forEach { m ->
      val full = m.value
      val path = m.groupValues[1]
      if (!path.startsWith("http") && seen.add(full)) {
        out.add(
          DetectedOutputLink(
            text = full,
            isUrl = false,
            filePath = path,
            line = m.groupValues[2].toIntOrNull(),
            column = m.groupValues[3].toIntOrNull(),
          )
        )
      }
    }
    return out
  }
}
