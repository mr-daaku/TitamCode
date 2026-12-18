package com.example.fs

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ExistingEntryException(val name: String, val suggestion: String) :
  IllegalStateException("'$name' already exists in this folder.")

class WorkspaceRepository(private val context: Context) {

  @Volatile
  var workspaceRoot: File = File(context.filesDir, "titancode_workspace")
    private set

  @Volatile
  private var baselineDir: File = File(context.filesDir, "titancode_baseline")

  fun bindProjectRoot(projectDir: File, baselineSnapshotDir: File) {
    workspaceRoot = projectDir
    baselineDir = baselineSnapshotDir
    if (!workspaceRoot.exists()) workspaceRoot.mkdirs()
  }

  /**
   * Preserves baseline snapshot if one exists, without auto-creating any files in blank projects.
   */
  suspend fun ensureWorkspaceDirsOnly() = withContext(Dispatchers.IO) {
    if (!workspaceRoot.exists()) workspaceRoot.mkdirs()
  }

  fun syncBaselineFromWorkspace() {
    baselineDir.deleteRecursively()
    baselineDir.mkdirs()
    if (workspaceRoot.exists()) {
      workspaceRoot.copyRecursively(baselineDir, overwrite = true)
    }
  }

  suspend fun listAllNodes(scmStatusMap: Map<String, String> = emptyMap()): List<FsNode> = withContext(Dispatchers.IO) {
    if (!workspaceRoot.exists()) return@withContext emptyList()
    val ignoreRules = parseGitIgnore(File(workspaceRoot, ".gitignore"))
    val result = mutableListOf<FsNode>()

    fun naturalCompare(a: File, b: File): Int {
      if (a.isDirectory != b.isDirectory) return if (a.isDirectory) -1 else 1
      return compareNaturalStrings(a.name, b.name)
    }

    fun walk(dir: File, depth: Int) {
      val children = dir.listFiles()?.sortedWith(::naturalCompare) ?: return
      for (file in children) {
        if (file.name == ".titan_git_meta") continue
        val rel = file.relativeTo(workspaceRoot).path.replace(File.separatorChar, '/')
        val ignored = isIgnoredByRules(rel, file.isDirectory, ignoreRules)
        result.add(
          FsNode(
            path = rel,
            name = file.name,
            isDirectory = file.isDirectory,
            sizeBytes = if (file.isDirectory) 0L else file.length(),
            lastModified = file.lastModified(),
            depth = depth,
            gitStatus = scmStatusMap[rel],
            isGitIgnored = ignored,
          )
        )
        if (file.isDirectory) {
          walk(file, depth + 1)
        }
      }
    }
    walk(workspaceRoot, 0)
    result
  }

  suspend fun readFile(relativePath: String): String = withContext(Dispatchers.IO) {
    val target = resolveSafe(relativePath)
    if (!target.exists() || target.isDirectory) return@withContext ""
    val maxBytes = 5L * 1024L * 1024L
    if (target.length() > maxBytes) {
      target.inputStream().bufferedReader().use { reader ->
        val buf = CharArray(512 * 1024)
        val count = reader.read(buf)
        val prefix = if (count > 0) String(buf, 0, count) else ""
        "$prefix\n\n// [TitanCode] File truncated at 512 KB preview (total ${target.length()} bytes)"
      }
    } else {
      target.readText()
    }
  }

  suspend fun readBaselineFile(relativePath: String): String? = withContext(Dispatchers.IO) {
    val target = File(baselineDir, relativePath)
    if (target.exists() && target.isFile) target.readText() else null
  }

  suspend fun writeFile(relativePath: String, content: String) = withContext(Dispatchers.IO) {
    val target = resolveSafe(relativePath)
    target.parentFile?.mkdirs()
    target.writeText(content)
  }

  fun siblingNames(parentDirPath: String): Set<String> {
    val parent = if (parentDirPath.isBlank()) workspaceRoot else resolveSafe(parentDirPath)
    return parent.listFiles()?.map { it.name }?.toSet() ?: emptySet()
  }

  suspend fun createFile(parentDirPath: String, fileName: String, overwrite: Boolean = false): FsNode = withContext(Dispatchers.IO) {
    val cleanName = fileName.trim()
    val siblings = siblingNames(parentDirPath)
    if (!overwrite) {
      when (val check = NameValidator.validateUniqueEntryInFolder(cleanName, siblings)) {
        is ValidationResult.Invalid -> {
          if (cleanName in siblings) {
            throw ExistingEntryException(cleanName, check.suggestion ?: NameValidator.makeCopyName(cleanName, siblings))
          }
          throw IllegalArgumentException(check.reason)
        }
        ValidationResult.Valid -> Unit
      }
    } else {
      when (val base = NameValidator.validateEntryName(cleanName)) {
        is ValidationResult.Invalid -> throw IllegalArgumentException(base.reason)
        ValidationResult.Valid -> Unit
      }
    }
    val rel = if (parentDirPath.isBlank()) cleanName else "$parentDirPath/$cleanName"
    val target = resolveSafe(rel)
    if (overwrite && target.exists() && target.isDirectory) {
      target.deleteRecursively()
    }
    target.parentFile?.mkdirs()
    target.writeText("")
    FsNode(rel, target.name, false, target.length(), target.lastModified())
  }

  suspend fun createFolder(parentDirPath: String, folderName: String, overwrite: Boolean = false): FsNode = withContext(Dispatchers.IO) {
    val cleanName = folderName.trim()
    val siblings = siblingNames(parentDirPath)
    if (!overwrite) {
      when (val check = NameValidator.validateUniqueEntryInFolder(cleanName, siblings)) {
        is ValidationResult.Invalid -> {
          if (cleanName in siblings) {
            throw ExistingEntryException(cleanName, check.suggestion ?: NameValidator.makeCopyName(cleanName, siblings))
          }
          throw IllegalArgumentException(check.reason)
        }
        ValidationResult.Valid -> Unit
      }
    } else {
      when (val base = NameValidator.validateEntryName(cleanName)) {
        is ValidationResult.Invalid -> throw IllegalArgumentException(base.reason)
        ValidationResult.Valid -> Unit
      }
    }
    val rel = if (parentDirPath.isBlank()) cleanName else "$parentDirPath/$cleanName"
    val target = resolveSafe(rel)
    if (overwrite && target.exists() && target.isFile) {
      target.delete()
    }
    target.mkdirs()
    FsNode(rel, target.name, true, 0L, target.lastModified())
  }

  suspend fun rename(relativePath: String, newName: String): String = withContext(Dispatchers.IO) {
    val cleanName = newName.trim()
    val src = resolveSafe(relativePath)
    val parentDir = src.parentFile ?: workspaceRoot
    val siblings = parentDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
    when (val check = NameValidator.validateUniqueEntryInFolder(cleanName, siblings, ignoreName = src.name)) {
      is ValidationResult.Invalid -> {
        if (cleanName in siblings && cleanName != src.name) {
          throw ExistingEntryException(cleanName, check.suggestion ?: NameValidator.makeCopyName(cleanName, siblings))
        }
        throw IllegalArgumentException(check.reason)
      }
      ValidationResult.Valid -> Unit
    }
    val dst = File(parentDir, cleanName)
    if (!src.renameTo(dst)) {
      throw IllegalStateException("Could not rename '${src.name}' to '$cleanName'")
    }
    dst.relativeTo(workspaceRoot).path.replace(File.separatorChar, '/')
  }

  suspend fun duplicate(relativePath: String): FsNode = withContext(Dispatchers.IO) {
    val src = resolveSafe(relativePath)
    val parent = src.parentFile ?: workspaceRoot
    val siblings = parent.listFiles()?.map { it.name }?.toSet() ?: emptySet()
    val newName = NameValidator.makeCopyName(src.name, siblings)
    val candidate = File(parent, newName)
    if (src.isDirectory) {
      src.copyRecursively(candidate, overwrite = false)
    } else {
      src.copyTo(candidate, overwrite = false)
    }
    val rel = candidate.relativeTo(workspaceRoot).path.replace(File.separatorChar, '/')
    FsNode(rel, candidate.name, candidate.isDirectory, candidate.length(), candidate.lastModified())
  }

  suspend fun copyIntoFolder(sourcePath: String, targetFolderPath: String, resolution: ConflictResolution = ConflictResolution.KEEP_BOTH): FsNode? =
    withContext(Dispatchers.IO) {
      val src = resolveSafe(sourcePath)
      val targetDir = if (targetFolderPath.isBlank()) workspaceRoot else resolveSafe(targetFolderPath)
      if (!targetDir.exists()) targetDir.mkdirs()
      val siblings = targetDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
      val dstName = if (src.name in siblings) {
        when (resolution) {
          ConflictResolution.SKIP -> return@withContext null
          ConflictResolution.REPLACE -> src.name
          ConflictResolution.KEEP_BOTH -> NameValidator.makeCopyName(src.name, siblings)
        }
      } else {
        src.name
      }
      val dst = File(targetDir, dstName)
      if (dst.canonicalPath.startsWith(src.canonicalPath + File.separator)) {
        throw IllegalArgumentException("Cannot copy folder into itself.")
      }
      if (resolution == ConflictResolution.REPLACE && dst.exists()) {
        dst.deleteRecursively()
      }
      if (src.isDirectory) {
        src.copyRecursively(dst, overwrite = true)
      } else {
        src.copyTo(dst, overwrite = true)
      }
      val rel = dst.relativeTo(workspaceRoot).path.replace(File.separatorChar, '/')
      FsNode(rel, dst.name, dst.isDirectory, dst.length(), dst.lastModified())
    }

  suspend fun delete(relativePath: String) = withContext(Dispatchers.IO) {
    val target = resolveSafe(relativePath)
    if (target.exists()) {
      target.deleteRecursively()
    }
  }

  suspend fun move(
    sourcePath: String,
    targetFolderPath: String,
    resolution: ConflictResolution? = null,
  ): String = withContext(Dispatchers.IO) {
    val src = resolveSafe(sourcePath)
    val targetDir = if (targetFolderPath.isBlank()) workspaceRoot else resolveSafe(targetFolderPath)
    if (!targetDir.exists()) targetDir.mkdirs()
    if (src.parentFile?.canonicalPath == targetDir.canonicalPath) {
      return@withContext src.relativeTo(workspaceRoot).path.replace(File.separatorChar, '/')
    }
    val siblings = targetDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
    val destName = if (src.name in siblings) {
      when (resolution) {
        null -> throw ExistingEntryException(src.name, NameValidator.makeCopyName(src.name, siblings))
        ConflictResolution.SKIP -> return@withContext sourcePath
        ConflictResolution.REPLACE -> src.name
        ConflictResolution.KEEP_BOTH -> NameValidator.makeCopyName(src.name, siblings)
      }
    } else {
      src.name
    }
    val dst = File(targetDir, destName)
    if (dst.canonicalPath.startsWith(src.canonicalPath + File.separator)) {
      throw IllegalArgumentException("Cannot move a folder into itself.")
    }
    if (dst.exists()) dst.deleteRecursively()
    if (src.isDirectory) {
      src.copyRecursively(dst, overwrite = true)
      src.deleteRecursively()
    } else {
      src.copyTo(dst, overwrite = true)
      src.delete()
    }
    dst.relativeTo(workspaceRoot).path.replace(File.separatorChar, '/')
  }

  suspend fun importZipIntoCurrentWorkspace(
    uri: Uri,
    conflictResolution: ConflictResolution = ConflictResolution.KEEP_BOTH,
  ): Int = withContext(Dispatchers.IO) {
    var count = 0
    val entries = mutableListOf<Pair<String, ByteArray?>>()
    var totalSize = 0L
    val limitBytes = 100L * 1024L * 1024L
    context.contentResolver.openInputStream(uri)?.use { input ->
      ZipInputStream(BufferedInputStream(input)).use { zis ->
        var entry: ZipEntry? = zis.nextEntry
        while (entry != null) {
          val rawName = entry.name.replace('\\', '/').trimStart('/')
          if (rawName.contains("../") || rawName == ".." || rawName.startsWith("/")) {
            throw SecurityException("Blocked unsafe ZIP path: ${entry.name}")
          }
          if (!entry.isDirectory && rawName.isNotEmpty()) {
            val bytes = zis.readBytes()
            totalSize += bytes.size
            require(totalSize <= limitBytes) { "ZIP exceeds 100 MB safety limit." }
            entries.add(rawName to bytes)
          }
          zis.closeEntry()
          entry = zis.nextEntry
        }
      }
    }

    val stripped = stripSingleTopFolder(entries)
    for ((relPath, bytes) in stripped) {
      val outFile = resolveSafe(relPath)
      if (outFile.exists()) {
        when (conflictResolution) {
          ConflictResolution.SKIP -> continue
          ConflictResolution.REPLACE -> outFile.deleteRecursively()
          ConflictResolution.KEEP_BOTH -> {
            val parent = outFile.parentFile ?: workspaceRoot
            val siblings = parent.listFiles()?.map { it.name }?.toSet() ?: emptySet()
            val copyName = NameValidator.makeCopyName(outFile.name, siblings)
            val altFile = File(parent, copyName)
            altFile.parentFile?.mkdirs()
            if (bytes != null) altFile.writeBytes(bytes)
            count++
            continue
          }
        }
      }
      outFile.parentFile?.mkdirs()
      if (bytes != null) {
        outFile.writeBytes(bytes)
        count++
      }
    }
    count
  }

  suspend fun exportZip(uri: Uri): Int = withContext(Dispatchers.IO) {
    var count = 0
    context.contentResolver.openOutputStream(uri)?.use { output ->
      ZipOutputStream(BufferedOutputStream(output)).use { zos ->
        workspaceRoot.walkTopDown().forEach { file ->
          if (file == workspaceRoot) return@forEach
          val rel = file.relativeTo(workspaceRoot).path.replace(File.separatorChar, '/')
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

  suspend fun importDeviceFolder(treeUri: Uri): Int = withContext(Dispatchers.IO) {
    var count = 0
    val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
    val folderName = rootDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "imported_folder" }
    val destRoot = File(workspaceRoot, folderName)
    destRoot.mkdirs()

    fun copyTree(parentDocId: String, targetDir: File) {
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
      context.contentResolver.query(
        childrenUri,
        arrayOf(
          DocumentsContract.Document.COLUMN_DOCUMENT_ID,
          DocumentsContract.Document.COLUMN_DISPLAY_NAME,
          DocumentsContract.Document.COLUMN_MIME_TYPE,
        ),
        null,
        null,
        null,
      )?.use { cursor ->
        val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
        while (cursor.moveToNext()) {
          val docId = cursor.getString(idCol)
          val name = cursor.getString(nameCol) ?: continue
          val mime = cursor.getString(mimeCol) ?: ""
          if (name.startsWith(".git")) continue
          if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
            val sub = File(targetDir, name)
            sub.mkdirs()
            copyTree(docId, sub)
          } else {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val outFile = File(targetDir, name)
            context.contentResolver.openInputStream(docUri)?.use { input ->
              outFile.outputStream().use { out -> input.copyTo(out) }
              count++
            }
          }
        }
      }
    }

    copyTree(rootDocId, destRoot)
    count
  }

  private fun resolveSafe(relativePath: String): File {
    val clean = relativePath.trimStart('/')
    val candidate = File(workspaceRoot, clean)
    val rootCanonical = workspaceRoot.canonicalPath
    val targetCanonical = candidate.canonicalPath
    require(targetCanonical == rootCanonical || targetCanonical.startsWith(rootCanonical + File.separator)) {
      "Path escapes workspace: $relativePath"
    }
    return candidate
  }

  companion object {
    fun stripSingleTopFolder(entries: List<Pair<String, ByteArray?>>): List<Pair<String, ByteArray?>> {
      val nonEmpty = entries.filter { it.first.isNotBlank() && !it.first.startsWith("__MACOSX/") }
      if (nonEmpty.isEmpty()) return nonEmpty
      val firstSegments = nonEmpty.map { it.first.substringBefore('/') }.toSet()
      val allNested = nonEmpty.all { '/' in it.first }
      return if (firstSegments.size == 1 && allNested) {
        val prefix = firstSegments.first() + "/"
        nonEmpty.map { (path, bytes) -> path.removePrefix(prefix) to bytes }
      } else {
        nonEmpty
      }
    }

    fun compareNaturalStrings(a: String, b: String): Int {
      var i = 0
      var j = 0
      while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
          val sa = i
          while (i < a.length && a[i].isDigit()) i++
          val sb = j
          while (j < b.length && b[j].isDigit()) j++
          val na = a.substring(sa, i).toBigIntegerOrNull()
          val nb = b.substring(sb, j).toBigIntegerOrNull()
          if (na != null && nb != null && na != nb) return na.compareTo(nb)
        } else {
          val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
          if (cmp != 0) return cmp
          i++
          j++
        }
      }
      return a.length.compareTo(b.length)
    }

    private fun parseGitIgnore(file: File): List<String> {
      if (!file.exists() || !file.isFile) return emptyList()
      return runCatching {
        file.readLines()
          .map { it.trim() }
          .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("!") }
      }.getOrDefault(emptyList())
    }

    private fun isIgnoredByRules(relPath: String, isDir: Boolean, rules: List<String>): Boolean {
      if (rules.isEmpty()) return false
      val name = relPath.substringAfterLast('/')
      for (rule in rules) {
        val cleanRule = rule.trimEnd('/')
        if (rule.endsWith("/") && isDir && (relPath == cleanRule || name == cleanRule || relPath.startsWith("$cleanRule/"))) {
          return true
        }
        if (!cleanRule.contains('/') && !cleanRule.contains('*') && (name == cleanRule || relPath.split('/').any { it == cleanRule })) {
          return true
        }
        if (cleanRule.contains('*')) {
          val regex = Regex("^" + Regex.escape(cleanRule).replace("\\*", ".*") + "$")
          if (regex.matches(name) || regex.matches(relPath)) return true
        }
        if (relPath == cleanRule || relPath.startsWith("$cleanRule/")) return true
      }
      return false
    }
  }
}
