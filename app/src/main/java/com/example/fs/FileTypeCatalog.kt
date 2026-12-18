package com.example.fs

import androidx.compose.ui.graphics.Color

enum class CodeLanguage(val displayName: String, val badge: String) {
  JAVASCRIPT("JavaScript", "JS"),
  TYPESCRIPT("TypeScript", "TS"),
  REACT_JSX("React JSX", "JSX"),
  REACT_TSX("React TSX", "TSX"),
  PYTHON("Python", "PY"),
  HTML("HTML", "HTML"),
  CSS("CSS", "CSS"),
  JSON("JSON", "JSON"),
  MARKDOWN("Markdown", "MD"),
  YAML("YAML", "YML"),
  TOML("TOML", "TOML"),
  DOTENV("Dotenv", "ENV"),
  GIT_IGNORE("Git Ignore", "GIT"),
  SHELL("Shell", "SH"),
  SQL("SQL", "SQL"),
  KOTLIN("Kotlin", "KT"),
  JAVA("Java", "JAVA"),
  GO("Go", "GO"),
  RUST("Rust", "RS"),
  CPP("C/C++", "C++"),
  RUBY("Ruby", "RB"),
  PHP("PHP", "PHP"),
  LUA("Lua", "LUA"),
  DOCKER("Dockerfile", "DOCK"),
  PLAIN("Plain Text", "TXT");

  companion object {
    fun fromFileName(name: String): CodeLanguage = FileTypeCatalog.resolveFile(name).language
  }
}

data class FileTypeMeta(
  val badge: String,
  val emoji: String,
  val color: Color,
  val language: CodeLanguage,
  val isEnvFile: Boolean = false,
)

object FileTypeCatalog {
  private val folderIcons: Map<String, Pair<String, Color>> = mapOf(
    "src" to ("📦" to Color(0xFF42A5F5)),
    "app" to ("📱" to Color(0xFF26A69A)),
    "public" to ("🌐" to Color(0xFF66BB6A)),
    "static" to ("🌐" to Color(0xFF66BB6A)),
    "assets" to ("🎨" to Color(0xFFEC407A)),
    "images" to ("🖼️" to Color(0xFFAB47BC)),
    "img" to ("🖼️" to Color(0xFFAB47BC)),
    "components" to ("🧩" to Color(0xFF4FC3F7)),
    "pages" to ("📑" to Color(0xFF4FC3F7)),
    "routes" to ("🛣️" to Color(0xFF4FC3F7)),
    "utils" to ("🔧" to Color(0xFFFFB74D)),
    "helpers" to ("🔧" to Color(0xFFFFB74D)),
    "lib" to ("📚" to Color(0xFFBA68C8)),
    "test" to ("🧪" to Color(0xFF26C6DA)),
    "tests" to ("🧪" to Color(0xFF26C6DA)),
    "__tests__" to ("🧪" to Color(0xFF26C6DA)),
    "docs" to ("📖" to Color(0xFF90CAF9)),
    "node_modules" to ("📦" to Color(0xFF8D6E63)),
    ".git" to ("🔀" to Color(0xFFF05032)),
    ".github" to ("🐙" to Color(0xFF9E9E9E)),
    ".vscode" to ("⚙️" to Color(0xFF007ACC)),
    "dist" to ("📤" to Color(0xFF78909C)),
    "build" to ("🏗️" to Color(0xFF78909C)),
    "scripts" to ("⚡" to Color(0xFFFFCA28)),
    "config" to ("⚙️" to Color(0xFF90A4AE)),
  )

  fun folderBadge(folderName: String): Pair<String, Color> =
    folderIcons[folderName.lowercase()] ?: ("📁" to Color(0xFFCCA700))

  fun resolveFile(fileName: String): FileTypeMeta {
    val lower = fileName.lowercase()

    // 1. Exact special filenames & patterns (HIGHEST PRIORITY)
    if (lower == ".env" || lower.startsWith(".env.")) {
      return FileTypeMeta("ENV", "🔐", Color(0xFFECD53F), CodeLanguage.DOTENV, isEnvFile = true)
    }
    when (lower) {
      ".gitignore", ".gitattributes", ".gitmodules" ->
        return FileTypeMeta("GIT", "🙈", Color(0xFFF54D27), CodeLanguage.GIT_IGNORE)
      ".eslintrc", ".eslintrc.js", ".eslintrc.json", ".eslintrc.cjs", "eslint.config.js", "eslint.config.mjs" ->
        return FileTypeMeta("ESL", "🔍", Color(0xFF4B32C3), CodeLanguage.JSON)
      ".prettierrc", ".prettierrc.json", "prettier.config.js" ->
        return FileTypeMeta("PRT", "✨", Color(0xFFF7B93E), CodeLanguage.JSON)
      ".babelrc", "babel.config.js" ->
        return FileTypeMeta("BAB", "🐠", Color(0xFFF9DC3E), CodeLanguage.JSON)
      ".npmrc", ".nvmrc", ".node-version" ->
        return FileTypeMeta("NPM", "📦", Color(0xFFCB3837), CodeLanguage.PLAIN)
      ".editorconfig" ->
        return FileTypeMeta("CFG", "📐", Color(0xFFFEFEFE), CodeLanguage.PLAIN)
      ".dockerignore", "dockerfile" ->
        return FileTypeMeta("DOCK", "🐳", Color(0xFF2496ED), CodeLanguage.DOCKER)
      "docker-compose.yml", "docker-compose.yaml", "compose.yml", "compose.yaml" ->
        return FileTypeMeta("COMP", "🐙", Color(0xFF2496ED), CodeLanguage.YAML)
      "package.json" ->
        return FileTypeMeta("NPM", "📦", Color(0xFFCB3837), CodeLanguage.JSON)
      "package-lock.json" ->
        return FileTypeMeta("LOCK", "🔒", Color(0xFFCB3837), CodeLanguage.JSON)
      "tsconfig.json", "jsconfig.json" ->
        return FileTypeMeta("TSC", "🔷", Color(0xFF3178C6), CodeLanguage.JSON)
      "vite.config.ts", "vite.config.js", "vite.config.mjs" ->
        return FileTypeMeta("VITE", "⚡", Color(0xFF646CFF), CodeLanguage.JAVASCRIPT)
      "tailwind.config.js", "tailwind.config.ts" ->
        return FileTypeMeta("TW", "🌊", Color(0xFF38BDF8), CodeLanguage.JAVASCRIPT)
      "readme.md" ->
        return FileTypeMeta("MD", "📖", Color(0xFF519ABA), CodeLanguage.MARKDOWN)
      "license", "license.md", "license.txt" ->
        return FileTypeMeta("LIC", "⚖️", Color(0xFFD4AF37), CodeLanguage.PLAIN)
      "changelog.md" ->
        return FileTypeMeta("LOG", "📋", Color(0xFF519ABA), CodeLanguage.MARKDOWN)
      "makefile" ->
        return FileTypeMeta("MAKE", "🛠️", Color(0xFF6D8086), CodeLanguage.SHELL)
      "requirements.txt", "pyproject.toml" ->
        return FileTypeMeta("PY", "🐍", Color(0xFF3776AB), if (lower.endsWith(".toml")) CodeLanguage.TOML else CodeLanguage.PLAIN)
      "cargo.toml" ->
        return FileTypeMeta("CRG", "🦀", Color(0xFFDEA584), CodeLanguage.TOML)
      "go.mod" ->
        return FileTypeMeta("GO", "🐹", Color(0xFF00ADD8), CodeLanguage.GO)
    }

    if (lower.startsWith("dockerfile.")) {
      return FileTypeMeta("DOCK", "🐳", Color(0xFF2496ED), CodeLanguage.DOCKER)
    }
    if (lower.endsWith(".d.ts")) {
      return FileTypeMeta("d.TS", "📘", Color(0xFF3178C6), CodeLanguage.TYPESCRIPT)
    }
    if (lower.endsWith(".test.js") || lower.endsWith(".spec.js") || lower.endsWith(".test.ts") || lower.endsWith(".spec.ts")) {
      return FileTypeMeta("TEST", "🧪", Color(0xFF15C213), if (lower.endsWith(".ts")) CodeLanguage.TYPESCRIPT else CodeLanguage.JAVASCRIPT)
    }

    // 2. Extensions
    val ext = lower.substringAfterLast('.', "")
    return when (ext) {
      "js", "mjs", "cjs" -> FileTypeMeta("JS", "🟨", Color(0xFFF7DF1E), CodeLanguage.JAVASCRIPT)
      "jsx" -> FileTypeMeta("JSX", "⚛️", Color(0xFF61DAFB), CodeLanguage.REACT_JSX)
      "ts" -> FileTypeMeta("TS", "🔷", Color(0xFF3178C6), CodeLanguage.TYPESCRIPT)
      "tsx" -> FileTypeMeta("TSX", "⚛️", Color(0xFF3178C6), CodeLanguage.REACT_TSX)
      "py" -> FileTypeMeta("PY", "🐍", Color(0xFF3776AB), CodeLanguage.PYTHON)
      "html", "htm" -> FileTypeMeta("HTML", "🌐", Color(0xFFE34F26), CodeLanguage.HTML)
      "css" -> FileTypeMeta("CSS", "🎨", Color(0xFF1572B6), CodeLanguage.CSS)
      "scss", "sass" -> FileTypeMeta("SCSS", "💅", Color(0xFFCC6699), CodeLanguage.CSS)
      "json", "jsonc" -> FileTypeMeta("JSON", "📋", Color(0xFFCBCB41), CodeLanguage.JSON)
      "md", "markdown" -> FileTypeMeta("MD", "📝", Color(0xFF519ABA), CodeLanguage.MARKDOWN)
      "yaml", "yml" -> FileTypeMeta("YML", "⚙️", Color(0xFFCB171E), CodeLanguage.YAML)
      "toml" -> FileTypeMeta("TOML", "⚙️", Color(0xFF9C4221), CodeLanguage.TOML)
      "xml", "svg" -> FileTypeMeta(ext.uppercase(), if (ext == "svg") "🖼️" else "📐", Color(0xFFFFB13B), CodeLanguage.HTML)
      "sh", "bash", "zsh" -> FileTypeMeta("SH", "🖥️", Color(0xFF4EAA25), CodeLanguage.SHELL)
      "ps1" -> FileTypeMeta("PS1", "💠", Color(0xFF012456), CodeLanguage.SHELL)
      "sql", "db", "sqlite" -> FileTypeMeta("SQL", "🗄️", Color(0xFF003B57), CodeLanguage.SQL)
      "kt", "kts" -> FileTypeMeta("KT", "🟣", Color(0xFF7F52FF), CodeLanguage.KOTLIN)
      "java" -> FileTypeMeta("JAVA", "☕", Color(0xFFED8B00), CodeLanguage.JAVA)
      "go" -> FileTypeMeta("GO", "🐹", Color(0xFF00ADD8), CodeLanguage.GO)
      "rs" -> FileTypeMeta("RS", "🦀", Color(0xFFDEA584), CodeLanguage.RUST)
      "c", "h", "cpp", "hpp", "cc" -> FileTypeMeta("C++", "⚡", Color(0xFF00599C), CodeLanguage.CPP)
      "rb" -> FileTypeMeta("RB", "💎", Color(0xFFCC342D), CodeLanguage.RUBY)
      "php" -> FileTypeMeta("PHP", "🐘", Color(0xFF777BB4), CodeLanguage.PHP)
      "lua" -> FileTypeMeta("LUA", "🌙", Color(0xFF000080), CodeLanguage.LUA)
      "png", "jpg", "jpeg", "gif", "webp", "ico" -> FileTypeMeta(ext.uppercase(), "🖼️", Color(0xFFA074C4), CodeLanguage.PLAIN)
      "zip", "tar", "gz", "7z" -> FileTypeMeta("ZIP", "🗜️", Color(0xFFAFB42B), CodeLanguage.PLAIN)
      "pdf" -> FileTypeMeta("PDF", "📕", Color(0xFFF40F02), CodeLanguage.PLAIN)
      "txt" -> FileTypeMeta("TXT", "📄", Color(0xFF9E9E9E), CodeLanguage.PLAIN)
      "log" -> FileTypeMeta("LOG", "📜", Color(0xFF9E9E9E), CodeLanguage.PLAIN)
      else -> FileTypeMeta("TXT", "📄", Color(0xFF9E9E9E), CodeLanguage.PLAIN)
    }
  }

  fun formatSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format("%.1f MB", mb)
  }
}
