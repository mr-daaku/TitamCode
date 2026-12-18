package com.example.run

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.fs.CodeLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

enum class PackTier(val label: String) {
  BUILTIN("Built-in (offline)"),
  DOWNLOADABLE("Downloadable WASM Pack"),
  REMOTE_ONLY("Needs Server (Remote PTY)"),
}

data class LanguagePackInfo(
  val id: String,
  val name: String,
  val version: String,
  val tier: PackTier,
  val estimatedSizeLabel: String,
  val extensions: List<String>,
  val downloadUrl: String? = null,
  val installed: Boolean = false,
  val installedBytes: Long = 0L,
  val progress: Float? = null, // non-null while downloading
  val updateAvailable: Boolean = false,
  val error: String? = null,
)

class LanguagePackManager(private val context: Context) {

  val packsDir: File = File(context.filesDir, "titancode_lang_packs").apply { mkdirs() }
  private val metaFile: File = File(packsDir, "installed_packs.json")

  private val client = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(90, TimeUnit.SECONDS)
    .followRedirects(true)
    .build()

  private val catalog: List<LanguagePackInfo> = listOf(
    LanguagePackInfo(
      id = "javascript",
      name = "JavaScript / Node",
      version = "20.12",
      tier = PackTier.BUILTIN,
      estimatedSizeLabel = "Built-in",
      extensions = listOf("js", "mjs", "cjs", "jsx"),
      installed = true,
    ),
    LanguagePackInfo(
      id = "html",
      name = "HTML / CSS",
      version = "5.0",
      tier = PackTier.BUILTIN,
      estimatedSizeLabel = "Built-in",
      extensions = listOf("html", "htm", "css"),
      installed = true,
    ),
    LanguagePackInfo(
      id = "markdown",
      name = "Markdown",
      version = "1.0",
      tier = PackTier.BUILTIN,
      estimatedSizeLabel = "Built-in",
      extensions = listOf("md", "markdown"),
      installed = true,
    ),
    LanguagePackInfo(
      id = "titanshell",
      name = "TitanShell",
      version = "0.1.2",
      tier = PackTier.BUILTIN,
      estimatedSizeLabel = "Built-in",
      extensions = listOf("sh", "ps1"),
      installed = true,
    ),
    LanguagePackInfo(
      id = "typescript",
      name = "TypeScript (Sucrase)",
      version = "3.35.0",
      tier = PackTier.DOWNLOADABLE,
      estimatedSizeLabel = "~1.5 MB",
      extensions = listOf("ts", "tsx"),
      downloadUrl = "https://cdn.jsdelivr.net/npm/sucrase@3.35.0/+esm",
    ),
    LanguagePackInfo(
      id = "python",
      name = "Python 3 (Pyodide)",
      version = "0.26.2",
      tier = PackTier.DOWNLOADABLE,
      estimatedSizeLabel = "~12 MB",
      extensions = listOf("py"),
      downloadUrl = "https://cdn.jsdelivr.net/pyodide/v0.26.2/full/pyodide.js",
    ),
    LanguagePackInfo(
      id = "sqlite",
      name = "SQLite (sql.js)",
      version = "1.11.0",
      tier = PackTier.DOWNLOADABLE,
      estimatedSizeLabel = "~1.5 MB",
      extensions = listOf("sql", "sqlite", "db"),
      downloadUrl = "https://cdn.jsdelivr.net/npm/sql.js@1.11.0/dist/sql-wasm.js",
    ),
    LanguagePackInfo(
      id = "lua",
      name = "Lua (Wasmoon)",
      version = "1.16.0",
      tier = PackTier.DOWNLOADABLE,
      estimatedSizeLabel = "~0.5 MB",
      extensions = listOf("lua"),
      downloadUrl = "https://cdn.jsdelivr.net/npm/wasmoon@1.16.0/+esm",
    ),
    LanguagePackInfo(
      id = "ruby",
      name = "Ruby (ruby.wasm)",
      version = "2.6.2",
      tier = PackTier.DOWNLOADABLE,
      estimatedSizeLabel = "~15 MB",
      extensions = listOf("rb"),
      downloadUrl = "https://cdn.jsdelivr.net/npm/@ruby/3.3-wasm-wasi@2.6.2/dist/browser.umd.js",
    ),
    LanguagePackInfo(
      id = "php",
      name = "PHP (php-wasm)",
      version = "0.0.9",
      tier = PackTier.DOWNLOADABLE,
      estimatedSizeLabel = "~6 MB",
      extensions = listOf("php"),
      downloadUrl = "https://cdn.jsdelivr.net/npm/php-wasm@0.0.9/PhpWeb.mjs",
    ),
    LanguagePackInfo("cpp", "C / C++", "Remote", PackTier.REMOTE_ONLY, "Needs server", listOf("c", "cpp", "h", "hpp")),
    LanguagePackInfo("java", "Java", "Remote", PackTier.REMOTE_ONLY, "Needs server", listOf("java")),
    LanguagePackInfo("go", "Go", "Remote", PackTier.REMOTE_ONLY, "Needs server", listOf("go")),
    LanguagePackInfo("rust", "Rust", "Remote", PackTier.REMOTE_ONLY, "Needs server", listOf("rs")),
    LanguagePackInfo("csharp", "C#", "Remote", PackTier.REMOTE_ONLY, "Needs server", listOf("cs")),
  )

  private val _packs = MutableStateFlow(loadMergedState())
  val packs: StateFlow<List<LanguagePackInfo>> = _packs.asStateFlow()

  fun reload() {
    _packs.value = loadMergedState()
  }

  private fun loadMergedState(): List<LanguagePackInfo> {
    val installedJson = if (metaFile.exists()) {
      runCatching { JSONObject(metaFile.readText()) }.getOrDefault(JSONObject())
    } else JSONObject()

    return catalog.map { base ->
      if (base.tier == PackTier.BUILTIN) {
        base.copy(installed = true)
      } else {
        val packDir = File(packsDir, base.id)
        val bundle = File(packDir, "runtime.js")
        val entry = installedJson.optJSONObject(base.id)
        val isInstalled = entry != null && bundle.exists() && bundle.length() > 0L
        val installedVer = entry?.optString("version", base.version) ?: base.version
        base.copy(
          installed = isInstalled,
          installedBytes = if (isInstalled) bundle.length() else 0L,
          updateAvailable = isInstalled && installedVer != base.version,
        )
      }
    }
  }

  fun totalStorageBytes(): Long =
    _packs.value.sumOf { it.installedBytes }

  fun isInstalled(packId: String): Boolean =
    _packs.value.firstOrNull { it.id == packId }?.installed == true

  fun packForLanguage(language: CodeLanguage): LanguagePackInfo? = when (language) {
    CodeLanguage.JAVASCRIPT, CodeLanguage.REACT_JSX -> _packs.value.firstOrNull { it.id == "javascript" }
    CodeLanguage.TYPESCRIPT, CodeLanguage.REACT_TSX -> _packs.value.firstOrNull { it.id == "typescript" }
    CodeLanguage.PYTHON -> _packs.value.firstOrNull { it.id == "python" }
    CodeLanguage.SQL -> _packs.value.firstOrNull { it.id == "sqlite" }
    CodeLanguage.LUA -> _packs.value.firstOrNull { it.id == "lua" }
    CodeLanguage.RUBY -> _packs.value.firstOrNull { it.id == "ruby" }
    CodeLanguage.PHP -> _packs.value.firstOrNull { it.id == "php" }
    CodeLanguage.CPP -> _packs.value.firstOrNull { it.id == "cpp" }
    CodeLanguage.JAVA -> _packs.value.firstOrNull { it.id == "java" }
    CodeLanguage.GO -> _packs.value.firstOrNull { it.id == "go" }
    CodeLanguage.RUST -> _packs.value.firstOrNull { it.id == "rust" }
    CodeLanguage.HTML, CodeLanguage.CSS -> _packs.value.firstOrNull { it.id == "html" }
    CodeLanguage.MARKDOWN -> _packs.value.firstOrNull { it.id == "markdown" }
    else -> null
  }

  fun readInstalledBundle(packId: String): String? {
    val file = File(File(packsDir, packId), "runtime.js")
    return if (file.exists() && file.length() > 0L) file.readText() else null
  }

  fun isOnWifi(): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
      caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
  }

  suspend fun installPack(packId: String, wifiOnly: Boolean): Result<LanguagePackInfo> =
    withContext(Dispatchers.IO) {
      val pack = _packs.value.firstOrNull { it.id == packId }
        ?: return@withContext Result.failure(IllegalArgumentException("Unknown language pack: $packId"))
      if (pack.tier == PackTier.BUILTIN) return@withContext Result.success(pack)
      if (pack.tier == PackTier.REMOTE_ONLY || pack.downloadUrl == null) {
        return@withContext Result.failure(IllegalStateException("${pack.name} requires a remote PTY server."))
      }
      if (wifiOnly && !isOnWifi()) {
        return@withContext Result.failure(IllegalStateException("Wi-Fi only mode is enabled in Settings → Languages."))
      }

      updatePackState(packId) { it.copy(progress = 0.05f, error = null) }
      return@withContext try {
        val req = Request.Builder().url(pack.downloadUrl).header("User-Agent", "TitanCode/0.1.2").build()
        val resp = client.newCall(req).execute()
        if (!resp.isSuccessful) {
          val msg = "Download failed (HTTP ${resp.code})"
          updatePackState(packId) { it.copy(progress = null, error = msg) }
          Result.failure(IllegalStateException(msg))
        } else {
          val body = resp.body ?: error("Empty response")
          val total = body.contentLength()
          val packDir = File(packsDir, packId).apply { mkdirs() }
          val targetFile = File(packDir, "runtime.js")
          body.byteStream().use { input ->
            targetFile.outputStream().use { output ->
              val buf = ByteArray(16 * 1024)
              var downloaded = 0L
              while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                output.write(buf, 0, read)
                downloaded += read
                val pct = if (total > 0) (downloaded.toFloat() / total).coerceIn(0.1f, 0.99f) else 0.5f
                updatePackState(packId) { it.copy(progress = pct) }
              }
            }
          }
          saveInstalledMeta(pack.id, pack.version, targetFile.length())
          val done = pack.copy(installed = true, installedBytes = targetFile.length(), progress = null, error = null, updateAvailable = false)
          updatePackState(packId) { done }
          Result.success(done)
        }
      } catch (e: Exception) {
        val msg = "Offline or unreachable: ${e.message ?: "check network"}"
        updatePackState(packId) { it.copy(progress = null, error = msg) }
        Result.failure(e)
      }
    }

  suspend fun removePack(packId: String) = withContext(Dispatchers.IO) {
    File(packsDir, packId).deleteRecursively()
    val json = if (metaFile.exists()) runCatching { JSONObject(metaFile.readText()) }.getOrDefault(JSONObject()) else JSONObject()
    json.remove(packId)
    metaFile.writeText(json.toString(2))
    _packs.update { list ->
      list.map { if (it.id == packId && it.tier == PackTier.DOWNLOADABLE) it.copy(installed = false, installedBytes = 0L, error = null) else it }
    }
  }

  private fun saveInstalledMeta(packId: String, version: String, bytes: Long) {
    packsDir.mkdirs()
    val json = if (metaFile.exists()) runCatching { JSONObject(metaFile.readText()) }.getOrDefault(JSONObject()) else JSONObject()
    json.put(packId, JSONObject().put("version", version).put("bytes", bytes).put("installedAt", System.currentTimeMillis()))
    metaFile.writeText(json.toString(2))
  }

  private fun updatePackState(packId: String, transform: (LanguagePackInfo) -> LanguagePackInfo) {
    _packs.update { list -> list.map { if (it.id == packId) transform(it) else it } }
  }
}
