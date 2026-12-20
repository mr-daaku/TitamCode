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
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class PackTier(val label: String) {
  PREINSTALLED("Preinstalled in Linux runtime"),
  OPTIONAL("Optional (install via apt/titan)"),
}

data class LanguagePackInfo(
  val id: String,
  val name: String,
  val category: String,
  val version: String,
  val availableVersions: List<String>,
  val tier: PackTier,
  val sizeMb: Int,
  val description: String,
  val extensions: List<String>,
  val aptPackages: List<String>,
  val installCmd: String,
  val removeCmd: String,
  val binaryCheck: String,
  val sha256: String = "",
  val installed: Boolean = false,
  val installedVersion: String? = null,
  val progress: Float? = null,
  val updateAvailable: Boolean = false,
  val error: String? = null,
) {
  val estimatedSizeLabel: String
    get() = if (tier == PackTier.PREINSTALLED) "Preinstalled (~$sizeMb MB)" else "~$sizeMb MB"
}

data class TitanPackManifest(
  val id: String,
  val version: String,
  val createdAtMs: Long,
  val filesSha256: Map<String, String>,
)

/**
 * Offline `.titanpack` archive exporter/importer with manifest SHA-256 verification
 * and strict path-traversal guards.
 */
object TitanPackArchive {

  fun sha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return digest.joinToString("") { "%02x".format(it) }
  }

  fun sha256Hex(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buf = ByteArray(16 * 1024)
      while (true) {
        val n = input.read(buf)
        if (n <= 0) break
        md.update(buf, 0, n)
      }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
  }

  fun verifyFileSha256(file: File, expectedHex: String): Boolean {
    if (expectedHex.isBlank()) return true
    if (!file.exists()) return false
    return sha256Hex(file).equals(expectedHex.trim(), ignoreCase = true)
  }

  fun exportPack(
    id: String,
    version: String,
    payloadFiles: Map<String, ByteArray>,
    outputStream: OutputStream,
  ): TitanPackManifest {
    val hashes = linkedMapOf<String, String>()
    payloadFiles.forEach { (relPath, data) ->
      val clean = relPath.replace('\\', '/').trimStart('/')
      require(clean.isNotEmpty() && !clean.contains("../") && clean != "..") {
        "Invalid pack entry path: $relPath"
      }
      hashes[clean] = sha256Hex(data)
    }
    val manifest = TitanPackManifest(
      id = id,
      version = version,
      createdAtMs = System.currentTimeMillis(),
      filesSha256 = hashes,
    )
    val manifestJson = JSONObject().apply {
      put("id", manifest.id)
      put("version", manifest.version)
      put("createdAtMs", manifest.createdAtMs)
      put("files", JSONObject().apply { hashes.forEach { (k, v) -> put(k, v) } })
    }.toString(2).toByteArray(Charsets.UTF_8)

    ZipOutputStream(BufferedOutputStream(outputStream)).use { zos ->
      zos.putNextEntry(ZipEntry("manifest.json"))
      zos.write(manifestJson)
      zos.closeEntry()
      payloadFiles.forEach { (relPath, data) ->
        val clean = relPath.replace('\\', '/').trimStart('/')
        zos.putNextEntry(ZipEntry(clean))
        zos.write(data)
        zos.closeEntry()
      }
    }
    return manifest
  }

  fun importPack(inputStream: InputStream, destDir: File): TitanPackManifest {
    destDir.mkdirs()
    val canonicalDest = destDir.canonicalPath
    val entries = linkedMapOf<String, ByteArray>()

    ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
      var entry: ZipEntry? = zis.nextEntry
      while (entry != null) {
        val raw = entry.name.replace('\\', '/').trimStart('/')
        if (raw.contains("../") || raw == ".." || raw.startsWith("/")) {
          throw SecurityException("Blocked unsafe path in .titanpack: ${entry.name}")
        }
        if (!entry.isDirectory && raw.isNotEmpty()) {
          entries[raw] = zis.readBytes()
        }
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }

    val manifestBytes = entries["manifest.json"]
      ?: throw IllegalArgumentException("Invalid .titanpack: missing manifest.json")
    val obj = JSONObject(manifestBytes.toString(Charsets.UTF_8))
    val filesObj = obj.optJSONObject("files") ?: JSONObject()
    val expectedHashes = linkedMapOf<String, String>()
    val keys = filesObj.keys()
    while (keys.hasNext()) {
      val k = keys.next()
      expectedHashes[k] = filesObj.getString(k)
    }

    // Verify every file declared in manifest BEFORE writing anything.
    expectedHashes.forEach { (rel, expectedSha) ->
      val data = entries[rel]
        ?: throw IllegalArgumentException("Corrupt .titanpack: missing $rel")
      val actualSha = sha256Hex(data)
      if (!actualSha.equals(expectedSha, ignoreCase = true)) {
        throw SecurityException("SHA-256 mismatch for $rel")
      }
    }

    // Extract safely inside destDir.
    expectedHashes.keys.forEach { rel ->
      val target = File(destDir, rel)
      if (!target.canonicalPath.startsWith(canonicalDest + File.separator)) {
        throw SecurityException("Path escapes pack destination: $rel")
      }
      target.parentFile?.mkdirs()
      target.writeBytes(entries.getValue(rel))
    }

    return TitanPackManifest(
      id = obj.getString("id"),
      version = obj.optString("version", "0.0.0"),
      createdAtMs = obj.optLong("createdAtMs", 0L),
      filesSha256 = expectedHashes,
    )
  }
}

/**
 * Manages the bundled offline-first Linux Language & Tool catalog (no external CDNs/WASM packs).
 * Install/remove actions emit real `titan` commands executed inside the proot Linux terminal.
 */
class LanguagePackManager(private val context: Context) {

  val packsDir: File = File(context.filesDir, "titancode_lang_packs").apply { mkdirs() }
  private val metaFile: File = File(packsDir, "installed_packs.json")

  private val catalog: List<LanguagePackInfo> = loadBundledCatalog()

  private val _packs = MutableStateFlow(loadMergedState())
  val packs: StateFlow<List<LanguagePackInfo>> = _packs.asStateFlow()

  private fun loadBundledCatalog(): List<LanguagePackInfo> = runCatching {
    val raw = context.assets.open("titan/catalog.json").bufferedReader().use { it.readText() }
    parseCatalogJson(raw)
  }.getOrDefault(emptyList())

  fun reload() {
    _packs.value = loadMergedState()
  }

  fun search(query: String): List<LanguagePackInfo> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return _packs.value
    return _packs.value.filter {
      it.name.lowercase().contains(q) ||
        it.id.lowercase().contains(q) ||
        it.category.lowercase().contains(q) ||
        it.description.lowercase().contains(q) ||
        it.extensions.any { ext -> ext.lowercase().contains(q) }
    }
  }

  fun buildInstallCommand(
    packId: String,
    version: String? = null,
    mirrorUrl: String? = null,
  ): String {
    val pack = _packs.value.firstOrNull { it.id == packId } ?: return "titan lang install $packId"
    val mirrorPrefix = if (!mirrorUrl.isNullOrBlank() && mirrorUrl != DEFAULT_DEBIAN_MIRROR) {
      "titan mirror set '${mirrorUrl.replace("'", "")}' && "
    } else ""
    val targetSpec = if (!version.isNullOrBlank()) "$packId@$version" else packId
    val baseCmd = if (version.isNullOrBlank() && pack.installCmd.isNotBlank()) pack.installCmd
    else "titan lang install $targetSpec"
    return mirrorPrefix + baseCmd
  }

  fun buildRemoveCommand(packId: String): String {
    val pack = _packs.value.firstOrNull { it.id == packId } ?: return "titan lang remove $packId"
    return pack.removeCmd.ifBlank { "titan lang remove $packId" }
  }

  fun buildUseVersionCommand(packId: String, version: String): String =
    "titan lang use $packId@$version"

  fun markInstalledFromRuntime(packId: String, version: String? = null) {
    val pack = _packs.value.firstOrNull { it.id == packId } ?: return
    val ver = version ?: pack.version
    saveInstalledMeta(packId, ver)
    _packs.update { list ->
      list.map {
        if (it.id == packId) it.copy(installed = true, installedVersion = ver, error = null, progress = null)
        else it
      }
    }
  }

  fun markRemovedFromRuntime(packId: String) {
    removeInstalledMeta(packId)
    _packs.update { list ->
      list.map {
        if (it.id == packId && it.tier != PackTier.PREINSTALLED) {
          it.copy(installed = false, installedVersion = null, error = null, progress = null)
        } else it
      }
    }
  }

  fun isInstalled(packId: String): Boolean =
    _packs.value.firstOrNull { it.id == packId }?.installed == true

  fun packForExtension(ext: String): LanguagePackInfo? {
    val clean = ext.lowercase().trimStart('.')
    return _packs.value.firstOrNull { clean in it.extensions }
  }

  fun packForLanguage(language: CodeLanguage): LanguagePackInfo? = when (language) {
    CodeLanguage.JAVASCRIPT, CodeLanguage.REACT_JSX,
    CodeLanguage.TYPESCRIPT, CodeLanguage.REACT_TSX, -> _packs.value.firstOrNull { it.id == "nodejs" }
    CodeLanguage.PYTHON -> _packs.value.firstOrNull { it.id == "python3" }
    CodeLanguage.SQL -> _packs.value.firstOrNull { it.id == "sqlite" }
    CodeLanguage.LUA -> _packs.value.firstOrNull { it.id == "lua" }
    CodeLanguage.RUBY -> _packs.value.firstOrNull { it.id == "ruby" }
    CodeLanguage.PHP -> _packs.value.firstOrNull { it.id == "php" }
    CodeLanguage.CPP -> _packs.value.firstOrNull { it.id == "build-essential" }
    CodeLanguage.JAVA -> _packs.value.firstOrNull { it.id == "java" }
    CodeLanguage.GO -> _packs.value.firstOrNull { it.id == "go" }
    CodeLanguage.RUST -> _packs.value.firstOrNull { it.id == "rust" }
    else -> null
  }

  fun totalEstimatedInstalledMb(): Int =
    _packs.value.filter { it.installed }.sumOf { it.sizeMb }

  fun isOnWifi(): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
      caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
  }

  suspend fun exportOfflinePack(packId: String, outputStream: OutputStream): Result<TitanPackManifest> =
    withContext(Dispatchers.IO) {
      val pack = _packs.value.firstOrNull { it.id == packId }
        ?: return@withContext Result.failure(IllegalArgumentException("Unknown package: $packId"))
      runCatching {
        val specJson = JSONObject().apply {
          put("id", pack.id)
          put("name", pack.name)
          put("version", pack.version)
          put("aptPackages", JSONArray(pack.aptPackages))
          put("installCmd", pack.installCmd)
        }.toString(2).toByteArray(Charsets.UTF_8)
        TitanPackArchive.exportPack(
          id = pack.id,
          version = pack.version,
          payloadFiles = mapOf("package-spec.json" to specJson),
          outputStream = outputStream,
        )
      }
    }

  suspend fun importOfflinePack(inputStream: InputStream): Result<TitanPackManifest> =
    withContext(Dispatchers.IO) {
      runCatching {
        val staging = File(packsDir, "imported_${System.currentTimeMillis()}")
        val manifest = TitanPackArchive.importPack(inputStream, staging)
        val target = File(packsDir, manifest.id)
        target.deleteRecursively()
        staging.renameTo(target)
        saveInstalledMeta(manifest.id, manifest.version)
        reload()
        manifest
      }
    }

  private fun loadMergedState(): List<LanguagePackInfo> {
    val installedJson = if (metaFile.exists()) {
      runCatching { JSONObject(metaFile.readText()) }.getOrDefault(JSONObject())
    } else JSONObject()
    return catalog.map { base ->
      val entry = installedJson.optJSONObject(base.id)
      val installed = base.tier == PackTier.PREINSTALLED || entry != null
      val installedVer = entry?.optString("version", base.version) ?: if (installed) base.version else null
      base.copy(
        installed = installed,
        installedVersion = installedVer,
        updateAvailable = installed && installedVer != null && installedVer != base.version,
      )
    }
  }

  private fun saveInstalledMeta(packId: String, version: String) {
    packsDir.mkdirs()
    val json = if (metaFile.exists()) {
      runCatching { JSONObject(metaFile.readText()) }.getOrDefault(JSONObject())
    } else JSONObject()
    json.put(
      packId,
      JSONObject()
        .put("version", version)
        .put("installedAt", System.currentTimeMillis()),
    )
    metaFile.writeText(json.toString(2))
  }

  private fun removeInstalledMeta(packId: String) {
    if (!metaFile.exists()) return
    val json = runCatching { JSONObject(metaFile.readText()) }.getOrDefault(JSONObject())
    json.remove(packId)
    metaFile.writeText(json.toString(2))
  }

  companion object {
    const val DEFAULT_DEBIAN_MIRROR = "http://deb.debian.org/debian"

    fun parseCatalogJson(rawJson: String): List<LanguagePackInfo> {
      val root = JSONObject(rawJson)
      val arr = root.getJSONArray("packages")
      return buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.getJSONObject(i)
          val tierStr = obj.optString("tier", "optional").lowercase()
          val tier = if (tierStr == "preinstalled") PackTier.PREINSTALLED else PackTier.OPTIONAL
          val versions = buildList {
            val va = obj.optJSONArray("availableVersions")
            if (va != null) for (j in 0 until va.length()) add(va.getString(j))
          }
          val exts = buildList {
            val ea = obj.optJSONArray("extensions")
            if (ea != null) for (j in 0 until ea.length()) add(ea.getString(j))
          }
          val apt = buildList {
            val aa = obj.optJSONArray("aptPackages")
            if (aa != null) for (j in 0 until aa.length()) add(aa.getString(j))
          }
          add(
            LanguagePackInfo(
              id = obj.getString("id"),
              name = obj.getString("name"),
              category = obj.optString("category", "General"),
              version = obj.optString("version", "latest"),
              availableVersions = versions,
              tier = tier,
              sizeMb = obj.optInt("sizeMb", 0),
              description = obj.optString("description", ""),
              extensions = exts,
              aptPackages = apt,
              installCmd = obj.optString("installCmd", ""),
              removeCmd = obj.optString("removeCmd", ""),
              binaryCheck = obj.optString("binaryCheck", ""),
              sha256 = obj.optString("sha256", ""),
            ),
          )
        }
      }
    }
  }
}
