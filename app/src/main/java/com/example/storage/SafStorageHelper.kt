package com.example.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.fs.NameValidator
import com.example.fs.ValidationResult
import com.example.projects.ProjectRepository
import com.example.projects.SafImportReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Storage Access Framework (SAF) folder import & export helper using DocumentsContract directly
 * (no extra androidx.documentfile dependency required).
 *
 * Imports skip heavy regenerable folders (node_modules, .venv, target, build, dist) and
 * optionally .git, while guarding against path traversal and cancellation.
 */
object SafStorageHelper {

  val DEFAULT_SKIP_DIRS: Set<String> = setOf(
    "node_modules",
    ".venv",
    "venv",
    "__pycache__",
    "target",
    ".gradle",
    ".next",
    ".cache",
  )

  private const val MAX_IMPORT_FILES = 15_000
  private const val MAX_SINGLE_FILE_BYTES = 50L * 1024L * 1024L

  suspend fun importFolderTree(
    context: Context,
    repo: ProjectRepository,
    treeUri: Uri,
    requestedName: String? = null,
    includeGit: Boolean = false,
    skipDirs: Set<String> = DEFAULT_SKIP_DIRS,
    onProgress: (copiedFiles: Int, currentName: String) -> Unit = { _, _ -> },
  ): SafImportReport = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
    val rootName = queryDisplayName(context, treeUri, rootDocId)
      ?.takeIf { it.isNotBlank() }
      ?: "Imported Folder"

    val existingNames = repo.listSummaries().map { it.meta.name }
    val desired = requestedName?.takeIf { it.isNotBlank() } ?: rootName
    val finalName = if (NameValidator.validateProjectName(desired, existingNames) is ValidationResult.Valid) {
      desired.trim()
    } else {
      NameValidator.suggestUniqueProjectName(desired, existingNames)
    }

    val meta = repo.createBlankProject(finalName, iconEmoji = "📂", colorHex = 0xFF007ACC)
    val destRoot = repo.projectDir(meta.id)
    val destCanonical = destRoot.canonicalPath

    var importedCount = 0
    var skippedCount = 0
    var totalBytes = 0L
    val skippedReasons = mutableListOf<String>()

    suspend fun walkDir(parentDocId: String, relPrefix: String) {
      if (!currentCoroutineContext().isActive) return
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
      val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
      )
      resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
        while (cursor.moveToNext()) {
          if (!currentCoroutineContext().isActive) return
          val docId = cursor.getString(0) ?: continue
          val name = cursor.getString(1) ?: continue
          val mime = cursor.getString(2) ?: ""
          val size = if (cursor.isNull(3)) 0L else cursor.getLong(3)

          if (name == "." || name == ".." || name.contains('/') || name.contains('\\')) {
            skippedCount++
            if (skippedReasons.size < 20) skippedReasons.add("Unsafe name skipped: $name")
            continue
          }

          val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
          val relPath = if (relPrefix.isEmpty()) name else "$relPrefix/$name"

          if (isDir) {
            if (name in skipDirs || (!includeGit && name == ".git")) {
              skippedCount++
              if (skippedReasons.size < 20) skippedReasons.add("Skipped folder: $relPath/")
              continue
            }
            val targetDir = File(destRoot, relPath)
            if (targetDir.canonicalPath.startsWith(destCanonical + File.separator)) {
              targetDir.mkdirs()
              walkDir(docId, relPath)
            } else {
              skippedCount++
            }
          } else {
            if (importedCount >= MAX_IMPORT_FILES) {
              skippedCount++
              if (skippedReasons.size < 20) skippedReasons.add("Max file limit reached ($MAX_IMPORT_FILES)")
              continue
            }
            if (size > MAX_SINGLE_FILE_BYTES) {
              skippedCount++
              if (skippedReasons.size < 20) skippedReasons.add("Skipped large file (>50 MB): $relPath")
              continue
            }
            val target = File(destRoot, relPath)
            if (!target.canonicalPath.startsWith(destCanonical + File.separator)) {
              skippedCount++
              continue
            }
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val copied = runCatching {
              target.parentFile?.mkdirs()
              resolver.openInputStream(docUri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
              } ?: throw IllegalStateException("Stream unavailable")
              target.length()
            }
            if (copied.isSuccess) {
              importedCount++
              totalBytes += copied.getOrDefault(0L)
              if (importedCount % 10 == 0 || importedCount <= 5) {
                onProgress(importedCount, relPath)
              }
            } else {
              skippedCount++
              if (skippedReasons.size < 20) {
                skippedReasons.add("Unreadable: $relPath (${copied.exceptionOrNull()?.message ?: "error"})")
              }
            }
          }
        }
      }
    }

    walkDir(rootDocId, "")
    destRoot.copyRecursively(repo.baselineDir(meta.id), overwrite = true)
    onProgress(importedCount, "Done")
    SafImportReport(meta, importedCount, skippedCount, totalBytes, skippedReasons)
  }

  suspend fun exportProjectToTree(
    context: Context,
    repo: ProjectRepository,
    projectId: String,
    targetTreeUri: Uri,
    onProgress: (exportedFiles: Int, currentName: String) -> Unit = { _, _ -> },
  ): Int = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val sourceRoot = repo.projectDir(projectId)
    val meta = repo.getProjectMeta(projectId)
    val exportFolderName = NameValidator.sanitizeFolderSlug(meta?.name ?: projectId)
    val treeRootDocId = DocumentsContract.getTreeDocumentId(targetTreeUri)
    val treeRootDocUri = DocumentsContract.buildDocumentUriUsingTree(targetTreeUri, treeRootDocId)
    val exportRootUri = DocumentsContract.createDocument(
      resolver,
      treeRootDocUri,
      DocumentsContract.Document.MIME_TYPE_DIR,
      exportFolderName,
    ) ?: throw IllegalStateException("Unable to create export folder in destination.")

    var exported = 0
    val dirUriCache = mutableMapOf<String, Uri>("" to exportRootUri)

    sourceRoot.walkTopDown()
      .onEnter { dir -> dir.name != ".titan_git_meta" && dir.name != "node_modules" }
      .forEach { file ->
        if (file == sourceRoot) return@forEach
        val rel = file.relativeTo(sourceRoot).path.replace(File.separatorChar, '/')
        val parentRel = if ('/' in rel) rel.substringBeforeLast('/') else ""
        val parentUri = dirUriCache[parentRel] ?: return@forEach
        if (file.isDirectory) {
          val createdDir = runCatching {
            DocumentsContract.createDocument(
              resolver,
              parentUri,
              DocumentsContract.Document.MIME_TYPE_DIR,
              file.name,
            )
          }.getOrNull()
          if (createdDir != null) dirUriCache[rel] = createdDir
        } else {
          val docUri = runCatching {
            DocumentsContract.createDocument(
              resolver,
              parentUri,
              "application/octet-stream",
              file.name,
            )
          }.getOrNull() ?: return@forEach
          runCatching {
            resolver.openOutputStream(docUri)?.use { out ->
              file.inputStream().use { inp -> inp.copyTo(out) }
            }
            exported++
            if (exported % 10 == 0 || exported <= 5) onProgress(exported, rel)
          }
        }
      }

    onProgress(exported, "Done")
    exported
  }

  private fun queryDisplayName(context: Context, treeUri: Uri, docId: String): String? {
    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
    return runCatching {
      context.contentResolver.query(
        docUri,
        arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
        null,
        null,
        null,
      )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()
  }
}
