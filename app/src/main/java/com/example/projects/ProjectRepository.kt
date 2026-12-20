package com.example.projects

import android.content.Context
import android.net.Uri
import com.example.fs.ConflictResolution
import com.example.fs.FileTypeCatalog
import com.example.fs.NameValidator
import com.example.fs.ValidationResult
import com.example.fs.WorkspaceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ProjectRepository(private val context: Context) {

  val projectsBaseDir: File = File(context.filesDir, "titancode_projects")
  val overlaysBaseDir: File = File(context.filesDir, "overlays")
  private val trashBaseDir: File = File(context.filesDir, "titancode_trash")
  private val baselinesBaseDir: File = File(context.filesDir, "titancode_project_baselines")
  private val metaFile: File = File(projectsBaseDir, "projects_meta.json")
  private val legacyWorkspaceDir: File = File(context.filesDir, "titancode_workspace")
  private val legacyBaselineDir: File = File(context.filesDir, "titancode_baseline")

  private val httpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .followRedirects(true)
    .build()

  fun projectDir(projectId: String): File = File(projectsBaseDir, projectId)
  fun overlayDir(projectId: String): File = File(overlaysBaseDir, projectId)
  fun baselineDir(projectId: String): File = File(baselinesBaseDir, projectId)

  suspend fun ensureInitialized(): List<ProjectMeta> = withContext(Dispatchers.IO) {
    projectsBaseDir.mkdirs()
    baselinesBaseDir.mkdirs()

    if (!metaFile.exists()) {
      val migrated = mutableListOf<ProjectMeta>()
      if (legacyWorkspaceDir.exists() && !legacyWorkspaceDir.listFiles().isNullOrEmpty()) {
        val id = "proj_" + UUID.randomUUID().toString().take(8)
        val dest = projectDir(id).apply { mkdirs() }
        legacyWorkspaceDir.copyRecursively(dest, overwrite = true)
        if (legacyBaselineDir.exists()) {
          val baseDest = baselineDir(id).apply { mkdirs() }
          legacyBaselineDir.copyRecursively(baseDest, overwrite = true)
        }
        migrated.add(
          ProjectMeta(
            id = id,
            name = "Starter Workspace",
            iconEmoji = "⚡",
            colorHex = 0xFF007ACC,
          )
        )
      }
      saveMetaList(migrated)
      return@withContext migrated
    }
    loadMetaList()
  }

  suspend fun listSummaries(sortOrder: ProjectSortOrder = ProjectSortOrder.LAST_OPENED): List<ProjectSummary> =
    withContext(Dispatchers.IO) {
      val metas = loadMetaList()
      val summaries = metas.map { meta -> buildSummary(meta) }
      when (sortOrder) {
        ProjectSortOrder.LAST_OPENED -> summaries.sortedByDescending { it.meta.lastOpenedAt }
        ProjectSortOrder.CREATED -> summaries.sortedByDescending { it.meta.createdAt }
        ProjectSortOrder.NAME -> summaries.sortedWith(compareBy { it.meta.name.lowercase() })
      }
    }

  private fun buildSummary(meta: ProjectMeta): ProjectSummary {
    val dir = projectDir(meta.id)
    var count = 0
    var bytes = 0L
    val langCounts = mutableMapOf<String, Int>()
    if (dir.exists()) {
      dir.walkTopDown().forEach { f ->
        if (f.isFile && !f.path.contains(".titan_git_meta")) {
          count++
          bytes += f.length()
          val badge = FileTypeCatalog.resolveFile(f.name).badge
          if (badge != "TXT") {
            langCounts[badge] = (langCounts[badge] ?: 0) + 1
          }
        }
      }
    }
    val top = langCounts.entries.sortedByDescending { it.value }.take(3).map { it.key }
    return ProjectSummary(
      meta = meta,
      fileCount = count,
      totalSizeBytes = bytes,
      topLanguages = top,
    )
  }

  suspend fun createBlankProject(
    name: String,
    iconEmoji: String = "📁",
    colorHex: Long = 0xFF007ACC,
  ): ProjectMeta = withContext(Dispatchers.IO) {
    val existing = loadMetaList()
    when (val check = NameValidator.validateProjectName(name, existing.map { it.name })) {
      is ValidationResult.Invalid -> throw IllegalArgumentException(check.reason)
      ValidationResult.Valid -> Unit
    }
    val now = System.currentTimeMillis()
    val meta = ProjectMeta(
      id = generateId(name),
      name = name.trim(),
      iconEmoji = iconEmoji,
      colorHex = colorHex,
      createdAt = now,
      lastOpenedAt = now,
    )
    // CRITICAL: Blank projects start with ZERO files!
    projectDir(meta.id).mkdirs()
    baselineDir(meta.id).mkdirs()
    saveMetaList(existing + meta)
    meta
  }

  suspend fun createLinkedProject(
    name: String,
    hostPath: String,
    iconEmoji: String = "🔗",
    colorHex: Long = 0xFF0E639C,
  ): ProjectMeta = withContext(Dispatchers.IO) {
    val cleanHost = hostPath.trim()
    val hostFile = File(cleanHost)
    require(cleanHost.isNotEmpty() && hostFile.exists() && hostFile.isDirectory) {
      "Selected folder does not exist or is not accessible directly."
    }
    val existing = loadMetaList()
    val finalName = if (NameValidator.validateProjectName(name, existing.map { it.name }) is ValidationResult.Valid) {
      name.trim()
    } else {
      NameValidator.suggestUniqueProjectName(name, existing.map { it.name })
    }
    val now = System.currentTimeMillis()
    val meta = ProjectMeta(
      id = generateId(finalName),
      name = finalName,
      iconEmoji = iconEmoji,
      colorHex = colorHex,
      createdAt = now,
      lastOpenedAt = now,
      isLinkedFolder = true,
      linkedHostPath = hostFile.canonicalPath,
    )
    projectDir(meta.id).mkdirs()
    overlayDir(meta.id).mkdirs()
    baselineDir(meta.id).mkdirs()
    // Hint for git inside shared storage (symlinks & filemode unsupported on FAT/FUSE).
    val hintFile = File(overlayDir(meta.id), "git-linked-config.txt")
    hintFile.writeText(
      "git config core.symlinks false\n" +
        "git config core.filemode false\n",
    )
    saveMetaList(existing + meta)
    meta
  }

  suspend fun createTemplateProject(
    name: String,
    template: ProjectTemplate,
    iconEmoji: String = template.emoji,
    colorHex: Long = 0xFF007ACC,
  ): ProjectMeta = withContext(Dispatchers.IO) {
    if (template == ProjectTemplate.BLANK) {
      return@withContext createBlankProject(name, iconEmoji, colorHex)
    }
    val meta = createBlankProject(name, iconEmoji, colorHex)
    val root = projectDir(meta.id)
    when (template) {
      ProjectTemplate.BLANK -> Unit
      ProjectTemplate.NODE_STARTER -> {
        writeFile(root, "package.json", """{
  "name": "${NameValidator.sanitizeFolderSlug(meta.name)}",
  "version": "1.0.0",
  "type": "module",
  "scripts": {
    "start": "node index.mjs"
  }
}
""")
        writeFile(root, "index.mjs", """// ${meta.name} — Node ESM Starter
import os from "os";

console.log("Hello from ${meta.name}!");
console.log("Platform:", os.platform(), os.arch());
""")
        writeFile(root, ".gitignore", "node_modules/\n.env\n*.log\n")
      }
      ProjectTemplate.WEB_STARTER -> {
        writeFile(root, "index.html", """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>${meta.name}</title>
  <link rel="stylesheet" href="src/styles.css" />
</head>
<body>
  <main class="card">
    <h1>${meta.name}</h1>
    <p id="status">Tap Run to preview live in TitanCode.</p>
    <button id="btn">Clicks: 0</button>
  </main>
  <script src="src/app.js"></script>
</body>
</html>
""")
        writeFile(root, "src/styles.css", """body {
  margin: 0;
  min-height: 100vh;
  display: grid;
  place-items: center;
  background: #1e1e1e;
  color: #d4d4d4;
  font-family: system-ui, sans-serif;
}
.card {
  padding: 24px;
  border-radius: 10px;
  background: #252526;
  border: 1px solid #3c3c3c;
}
button {
  padding: 10px 16px;
  border: none;
  border-radius: 6px;
  background: #007acc;
  color: #fff;
  font-weight: 600;
}
""")
        writeFile(root, "src/app.js", """let clicks = 0;
const btn = document.getElementById("btn");
if (btn) {
  btn.addEventListener("click", () => {
    clicks++;
    btn.textContent = "Clicks: " + clicks;
  });
}
""")
      }
      ProjectTemplate.PYTHON_STARTER -> {
        writeFile(root, "main.py", """# ${meta.name} — Python Starter

def greet(name: str) -> str:
    return f"Hello from {name}!"

if __name__ == "__main__":
    print(greet("${meta.name}"))
""")
        writeFile(root, "requirements.txt", "# Add Python dependencies here\n")
      }
      ProjectTemplate.MARKDOWN_NOTES -> {
        writeFile(root, "README.md", """# ${meta.name}

Created in TitanCode.

## Notes
- Write markdown documentation here.
""")
      }
    }
    root.copyRecursively(baselineDir(meta.id), overwrite = true)
    meta
  }

  suspend fun importZipAsProject(
    uri: Uri,
    requestedName: String? = null,
    onProgress: (Float) -> Unit = {},
  ): ZipImportReport = withContext(Dispatchers.IO) {
    val entries = mutableListOf<Pair<String, ByteArray>>()
    var totalBytes = 0L
    val limitBytes = 100L * 1024L * 1024L

    context.contentResolver.openInputStream(uri)?.use { input ->
      ZipInputStream(BufferedInputStream(input)).use { zis ->
        var entry: ZipEntry? = zis.nextEntry
        while (entry != null) {
          val rawName = entry.name.replace('\\', '/').trimStart('/')
          if (rawName.contains("../") || rawName == ".." || rawName.startsWith("/")) {
            throw SecurityException("Blocked unsafe ZIP path: ${entry.name}")
          }
          if (!entry.isDirectory && rawName.isNotEmpty() && !rawName.startsWith("__MACOSX/")) {
            val bytes = zis.readBytes()
            totalBytes += bytes.size
            require(totalBytes <= limitBytes) { "ZIP archive exceeds 100 MB safety limit." }
            entries.add(rawName to bytes)
            onProgress((entries.size / (entries.size + 10f)).coerceIn(0.05f, 0.6f))
          }
          zis.closeEntry()
          entry = zis.nextEntry
        }
      }
    } ?: throw IllegalStateException("Unable to read ZIP stream.")

    require(entries.isNotEmpty()) { "ZIP archive contains no files." }

    val rawPairs = entries.map { it.first to it.second as ByteArray? }
    val stripped = WorkspaceRepository.stripSingleTopFolder(rawPairs)
    val wrapperFolderName = entries.firstOrNull()?.first?.substringBefore('/')?.takeIf {
      entries.all { e -> e.first.startsWith("$it/") }
    }
    val baseName = (requestedName?.takeIf { it.isNotBlank() }
      ?: wrapperFolderName
      ?: "Imported Project").trim()
    val existingNames = loadMetaList().map { it.name }
    val finalName = if (NameValidator.validateProjectName(baseName, existingNames) is ValidationResult.Valid) {
      baseName
    } else {
      NameValidator.suggestUniqueProjectName(baseName, existingNames)
    }

    val meta = createBlankProject(finalName, iconEmoji = "🗜️", colorHex = 0xFF0E639C)
    val root = projectDir(meta.id)
    var imported = 0
    val conflicts = mutableListOf<String>()

    stripped.forEachIndexed { idx, (relPath, bytes) ->
      if (bytes != null && relPath.isNotBlank()) {
        val out = File(root, relPath)
        if (!out.canonicalPath.startsWith(root.canonicalPath + File.separator)) {
          throw SecurityException("ZIP path escapes project folder: $relPath")
        }
        if (out.exists()) conflicts.add(relPath)
        out.parentFile?.mkdirs()
        out.writeBytes(bytes)
        imported++
      }
      if (stripped.isNotEmpty()) {
        onProgress(0.6f + 0.4f * ((idx + 1).toFloat() / stripped.size))
      }
    }
    root.copyRecursively(baselineDir(meta.id), overwrite = true)
    onProgress(1f)
    ZipImportReport(meta, imported, 0, totalBytes, conflicts)
  }

  suspend fun cloneGitUrlAsProject(
    gitUrl: String,
    requestedName: String? = null,
    onProgress: (Float, String) -> Unit = { _, _ -> },
  ): ProjectMeta = withContext(Dispatchers.IO) {
    val cleanUrl = gitUrl.trim().removeSuffix("/")
    require(cleanUrl.startsWith("https://") || cleanUrl.startsWith("http://")) {
      "Enter a valid HTTPS Git repository URL."
    }
    val repoSlug = cleanUrl.substringAfterLast('/').removeSuffix(".git").ifBlank { "cloned-repo" }
    val projectName = (requestedName?.takeIf { it.isNotBlank() } ?: repoSlug).let { desired ->
      val existing = loadMetaList().map { it.name }
      if (NameValidator.validateProjectName(desired, existing) is ValidationResult.Valid) desired
      else NameValidator.suggestUniqueProjectName(desired, existing)
    }

    val archiveCandidates = buildGitArchiveUrls(cleanUrl)
    var downloadedBytes: ByteArray? = null
    var lastError = "Failed to download repository archive"

    onProgress(0.15f, "Fetching repository archive...")
    for (archiveUrl in archiveCandidates) {
      val req = Request.Builder().url(archiveUrl).header("User-Agent", "TitanCode/0.2.0").build()
      val attempt = runCatching {
        httpClient.newCall(req).execute().use { resp ->
          if (resp.isSuccessful) resp.body?.bytes() else {
            lastError = "HTTP ${resp.code} from $archiveUrl"
            null
          }
        }
      }.getOrElse {
        lastError = it.message ?: "Network error"
        null
      }
      if (attempt != null && attempt.isNotEmpty()) {
        downloadedBytes = attempt
        break
      }
    }

    val zipBytes = downloadedBytes ?: throw IllegalStateException("$lastError. Ensure the repo is public and you are online.")
    onProgress(0.55f, "Extracting repository files...")

    val entries = mutableListOf<Pair<String, ByteArray?>>()
    ZipInputStream(BufferedInputStream(zipBytes.inputStream())).use { zis ->
      var entry: ZipEntry? = zis.nextEntry
      while (entry != null) {
        val raw = entry.name.replace('\\', '/').trimStart('/')
        if (!entry.isDirectory && raw.isNotEmpty() && !raw.contains("../")) {
          entries.add(raw to zis.readBytes())
        }
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }
    val stripped = WorkspaceRepository.stripSingleTopFolder(entries)
    val meta = createBlankProject(projectName, iconEmoji = "🐙", colorHex = 0xFFF05032)
    val root = projectDir(meta.id)
    for ((rel, bytes) in stripped) {
      if (bytes != null && rel.isNotBlank()) {
        val out = File(root, rel)
        if (out.canonicalPath.startsWith(root.canonicalPath + File.separator)) {
          out.parentFile?.mkdirs()
          out.writeBytes(bytes)
        }
      }
    }
    root.copyRecursively(baselineDir(meta.id), overwrite = true)
    onProgress(1f, "Cloned $projectName (${stripped.size} files)")
    meta
  }

  private fun buildGitArchiveUrls(cleanUrl: String): List<String> {
    val noGit = cleanUrl.removeSuffix(".git")
    return when {
      "github.com/" in noGit -> listOf(
        "$noGit/archive/refs/heads/main.zip",
        "$noGit/archive/refs/heads/master.zip",
      )
      "gitlab.com/" in noGit -> {
        val repoName = noGit.substringAfterLast('/')
        listOf(
          "$noGit/-/archive/main/$repoName-main.zip",
          "$noGit/-/archive/master/$repoName-master.zip",
        )
      }
      else -> listOf("$noGit/archive/refs/heads/main.zip")
    }
  }

  suspend fun exportProjectZip(projectId: String, uri: Uri): Int = withContext(Dispatchers.IO) {
    val root = projectDir(projectId)
    var count = 0
    context.contentResolver.openOutputStream(uri)?.use { output ->
      ZipOutputStream(BufferedOutputStream(output)).use { zos ->
        root.walkTopDown().forEach { file ->
          if (file == root) return@forEach
          val rel = file.relativeTo(root).path.replace(File.separatorChar, '/')
          if (rel.startsWith(".titan_git_meta")) return@forEach
          if (file.isDirectory) {
            zos.putNextEntry(ZipEntry("$rel/"))
            zos.closeEntry()
          } else {
            zos.putNextEntry(ZipEntry(rel))
            file.inputStream().use { it.copyTo(zos) }
            zos.closeEntry()
            count++
          }
        }
      }
    }
    count
  }

  suspend fun renameProject(projectId: String, newName: String): ProjectMeta = withContext(Dispatchers.IO) {
    val list = loadMetaList()
    val current = list.firstOrNull { it.id == projectId } ?: error("Project not found")
    when (val check = NameValidator.validateProjectName(newName, list.map { it.name }, ignoreCurrentName = current.name)) {
      is ValidationResult.Invalid -> throw IllegalArgumentException(check.reason)
      ValidationResult.Valid -> Unit
    }
    val updated = current.copy(name = newName.trim())
    saveMetaList(list.map { if (it.id == projectId) updated else it })
    updated
  }

  suspend fun duplicateProject(projectId: String): ProjectMeta = withContext(Dispatchers.IO) {
    val list = loadMetaList()
    val srcMeta = list.firstOrNull { it.id == projectId } ?: error("Project not found")
    val newName = NameValidator.suggestUniqueProjectName(srcMeta.name, list.map { it.name })
    val now = System.currentTimeMillis()
    val copyMeta = srcMeta.copy(
      id = generateId(newName),
      name = newName,
      createdAt = now,
      lastOpenedAt = now,
    )
    projectDir(srcMeta.id).copyRecursively(projectDir(copyMeta.id), overwrite = true)
    if (baselineDir(srcMeta.id).exists()) {
      baselineDir(srcMeta.id).copyRecursively(baselineDir(copyMeta.id), overwrite = true)
    } else {
      baselineDir(copyMeta.id).mkdirs()
    }
    saveMetaList(list + copyMeta)
    copyMeta
  }

  suspend fun deleteProject(projectId: String) = withContext(Dispatchers.IO) {
    val list = loadMetaList().filterNot { it.id == projectId }
    saveMetaList(list)
    projectDir(projectId).deleteRecursively()
    overlayDir(projectId).deleteRecursively()
    baselineDir(projectId).deleteRecursively()
  }

  suspend fun softDeleteProject(projectId: String): ProjectMeta? = withContext(Dispatchers.IO) {
    val list = loadMetaList()
    val target = list.firstOrNull { it.id == projectId } ?: return@withContext null
    saveMetaList(list.filterNot { it.id == projectId })
    val trashDir = File(trashBaseDir, projectId).apply { deleteRecursively(); mkdirs() }
    val pDir = projectDir(projectId)
    if (pDir.exists()) pDir.renameTo(File(trashDir, "files"))
    val oDir = overlayDir(projectId)
    if (oDir.exists()) oDir.renameTo(File(trashDir, "overlays"))
    val bDir = baselineDir(projectId)
    if (bDir.exists()) bDir.renameTo(File(trashDir, "baseline"))
    target
  }

  suspend fun restoreSoftDeletedProject(meta: ProjectMeta) = withContext(Dispatchers.IO) {
    val trashDir = File(trashBaseDir, meta.id)
    val files = File(trashDir, "files")
    if (files.exists()) {
      projectsBaseDir.mkdirs()
      files.renameTo(projectDir(meta.id))
    }
    val overlays = File(trashDir, "overlays")
    if (overlays.exists()) {
      overlaysBaseDir.mkdirs()
      overlays.renameTo(overlayDir(meta.id))
    }
    val base = File(trashDir, "baseline")
    if (base.exists()) {
      baselinesBaseDir.mkdirs()
      base.renameTo(baselineDir(meta.id))
    }
    trashDir.deleteRecursively()
    val list = loadMetaList().filterNot { it.id == meta.id }
    saveMetaList(list + meta)
  }

  suspend fun purgeSoftDeletedProject(projectId: String) = withContext(Dispatchers.IO) {
    File(trashBaseDir, projectId).deleteRecursively()
  }

  suspend fun updateProjectMeta(projectId: String, transform: (ProjectMeta) -> ProjectMeta): ProjectMeta? =
    withContext(Dispatchers.IO) {
      val list = loadMetaList()
      var updatedMeta: ProjectMeta? = null
      val next = list.map { meta ->
        if (meta.id == projectId) {
          transform(meta).also { updatedMeta = it }
        } else meta
      }
      saveMetaList(next)
      updatedMeta
    }

  suspend fun markOpened(projectId: String): ProjectMeta? = updateProjectMeta(projectId) {
    it.copy(lastOpenedAt = System.currentTimeMillis())
  }

  suspend fun getProjectMeta(projectId: String): ProjectMeta? = withContext(Dispatchers.IO) {
    loadMetaList().firstOrNull { it.id == projectId }
  }

  private fun writeFile(root: File, rel: String, content: String) {
    val target = File(root, rel)
    target.parentFile?.mkdirs()
    target.writeText(content)
  }

  private fun generateId(name: String): String =
    NameValidator.sanitizeFolderSlug(name).take(18) + "_" + UUID.randomUUID().toString().take(6)

  private fun loadMetaList(): List<ProjectMeta> {
    if (!metaFile.exists()) return emptyList()
    return runCatching {
      val arr = JSONArray(metaFile.readText())
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.getJSONObject(i)
          val expandedSet = obj.optJSONArray("expandedDirs")?.let { exp ->
            buildSet {
              for (j in 0 until exp.length()) add(exp.getString(j))
            }
          } ?: emptySet()
          val envObj = obj.optJSONObject("envVars")
          val envMap = if (envObj != null) {
            buildMap {
              val keys = envObj.keys()
              while (keys.hasNext()) {
                val k = keys.next()
                put(k, envObj.optString(k, ""))
              }
            }
          } else emptyMap()
          add(
            ProjectMeta(
              id = obj.getString("id"),
              name = obj.getString("name"),
              iconEmoji = obj.optString("iconEmoji", "⚡"),
              colorHex = obj.optLong("colorHex", 0xFF007ACC),
              createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
              lastOpenedAt = obj.optLong("lastOpenedAt", System.currentTimeMillis()),
              gitBranch = obj.optString("gitBranch", "main"),
              expandedDirs = expandedSet,
              envVars = envMap,
              isLinkedFolder = obj.optBoolean("isLinkedFolder", false),
              linkedHostPath = obj.optString("linkedHostPath", "").takeIf { it.isNotBlank() },
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  private fun saveMetaList(list: List<ProjectMeta>) {
    projectsBaseDir.mkdirs()
    val arr = JSONArray()
    list.forEach { meta ->
      val obj = JSONObject()
      obj.put("id", meta.id)
      obj.put("name", meta.name)
      obj.put("iconEmoji", meta.iconEmoji)
      obj.put("colorHex", meta.colorHex)
      obj.put("createdAt", meta.createdAt)
      obj.put("lastOpenedAt", meta.lastOpenedAt)
      obj.put("gitBranch", meta.gitBranch)
      obj.put("expandedDirs", JSONArray(meta.expandedDirs.toList()))
      val envObj = JSONObject()
      meta.envVars.forEach { (k, v) -> envObj.put(k, v) }
      obj.put("envVars", envObj)
      obj.put("isLinkedFolder", meta.isLinkedFolder)
      if (!meta.linkedHostPath.isNullOrBlank()) {
        obj.put("linkedHostPath", meta.linkedHostPath)
      }
      arr.put(obj)
    }
    metaFile.writeText(arr.toString(2))
  }
}
