package com.example.storage

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import com.example.fs.NameValidator
import com.example.fs.ValidationResult
import java.io.File
import java.io.FileNotFoundException

/**
 * Exposes TitanCode workspaces to the Android Files app and other SAF clients.
 * Authority: ${applicationId}.documents
 *
 * Strictly confines every document ID inside context.filesDir/titancode_projects
 * and validates created/renamed names with NameValidator.
 */
class TitanDocumentsProvider : DocumentsProvider() {

  private val baseDir: File
    get() = File(requireNotNull(context).filesDir, "titancode_projects").apply { mkdirs() }

  override fun onCreate(): Boolean = true

  override fun queryRoots(projection: Array<out String>?): Cursor {
    val cols = projection ?: DEFAULT_ROOT_PROJECTION
    val result = MatrixCursor(cols)
    val root = baseDir
    result.newRow().apply {
      add(Root.COLUMN_ROOT_ID, ROOT_ID)
      add(Root.COLUMN_SUMMARY, "TitanCode workspaces")
      add(
        Root.COLUMN_FLAGS,
        Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_LOCAL_ONLY,
      )
      add(Root.COLUMN_TITLE, "TitanCode")
      add(Root.COLUMN_DOCUMENT_ID, ROOT_DOC_ID)
      add(Root.COLUMN_MIME_TYPES, "*/*")
      add(Root.COLUMN_AVAILABLE_BYTES, root.usableSpace)
      add(Root.COLUMN_ICON, context?.applicationInfo?.icon ?: 0)
    }
    return result
  }

  override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
    val cols = projection ?: DEFAULT_DOCUMENT_PROJECTION
    val file = resolveSafeFile(documentId)
    return MatrixCursor(cols).apply { includeFile(this, documentId, file) }
  }

  override fun queryChildDocuments(
    parentDocumentId: String,
    projection: Array<out String>?,
    sortOrder: String?,
  ): Cursor {
    val cols = projection ?: DEFAULT_DOCUMENT_PROJECTION
    val parent = resolveSafeFile(parentDocumentId)
    if (!parent.isDirectory) throw FileNotFoundException("Not a directory: $parentDocumentId")
    val result = MatrixCursor(cols)
    parent.listFiles()
      ?.filterNot { it.name == "projects_meta.json" || it.name == ".titan_git_meta" }
      ?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
      ?.forEach { child ->
        includeFile(result, docIdForFile(child), child)
      }
    return result
  }

  override fun openDocument(
    documentId: String,
    mode: String,
    signal: CancellationSignal?,
  ): ParcelFileDescriptor {
    val file = resolveSafeFile(documentId)
    val accessMode = ParcelFileDescriptor.parseMode(mode)
    return ParcelFileDescriptor.open(file, accessMode)
  }

  override fun createDocument(
    parentDocumentId: String,
    mimeType: String,
    displayName: String,
  ): String {
    val parent = resolveSafeFile(parentDocumentId)
    if (!parent.isDirectory) throw FileNotFoundException("Parent is not a directory")
    if (NameValidator.validateEntryName(displayName) is ValidationResult.Invalid) {
      throw IllegalArgumentException("Invalid file or folder name: $displayName")
    }
    val candidate = File(parent, displayName.trim())
    val baseCanonical = baseDir.canonicalPath
    if (!candidate.canonicalPath.startsWith(baseCanonical + File.separator)) {
      throw SecurityException("Path escapes TitanCode workspace root")
    }
    val created = if (mimeType == Document.MIME_TYPE_DIR) {
      candidate.mkdirs()
    } else {
      candidate.parentFile?.mkdirs()
      candidate.createNewFile()
    }
    if (!created && !candidate.exists()) {
      throw IllegalStateException("Could not create $displayName")
    }
    return docIdForFile(candidate)
  }

  override fun renameDocument(documentId: String, displayName: String): String {
    val file = resolveSafeFile(documentId)
    if (file == baseDir) throw SecurityException("Cannot rename workspace root")
    if (NameValidator.validateEntryName(displayName) is ValidationResult.Invalid) {
      throw IllegalArgumentException("Invalid name: $displayName")
    }
    val target = File(file.parentFile ?: baseDir, displayName.trim())
    if (!target.canonicalPath.startsWith(baseDir.canonicalPath + File.separator)) {
      throw SecurityException("Target escapes workspace root")
    }
    if (!file.renameTo(target)) {
      throw IllegalStateException("Rename failed for $displayName")
    }
    return docIdForFile(target)
  }

  override fun deleteDocument(documentId: String) {
    val file = resolveSafeFile(documentId)
    if (file == baseDir) throw SecurityException("Cannot delete workspace root")
    if (!file.deleteRecursively()) {
      throw FileNotFoundException("Failed to delete $documentId")
    }
  }

  override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
    val parent = runCatching { resolveSafeFile(parentDocumentId) }.getOrNull() ?: return false
    val child = runCatching { resolveSafeFile(documentId) }.getOrNull() ?: return false
    return child.canonicalPath.startsWith(parent.canonicalPath + File.separator)
  }

  private fun resolveSafeFile(documentId: String): File {
    val root = baseDir
    if (documentId == ROOT_DOC_ID) return root
    val rel = documentId.removePrefix("$ROOT_DOC_ID:").trimStart('/')
    if (rel.isEmpty()) return root
    if (rel.contains("..")) throw SecurityException("Path traversal blocked: $documentId")
    val file = File(root, rel)
    val rootCanonical = root.canonicalPath
    val fileCanonical = file.canonicalPath
    if (fileCanonical != rootCanonical && !fileCanonical.startsWith(rootCanonical + File.separator)) {
      throw SecurityException("Document escapes root: $documentId")
    }
    if (!file.exists()) throw FileNotFoundException("Document not found: $documentId")
    return file
  }

  private fun docIdForFile(file: File): String {
    val rootCanonical = baseDir.canonicalPath
    val fileCanonical = file.canonicalPath
    if (fileCanonical == rootCanonical) return ROOT_DOC_ID
    val rel = fileCanonical.removePrefix(rootCanonical + File.separator).replace(File.separatorChar, '/')
    return "$ROOT_DOC_ID:$rel"
  }

  private fun includeFile(cursor: MatrixCursor, docId: String, file: File) {
    var flags = 0
    if (file.isDirectory && file.canWrite()) {
      flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE
    }
    if (file.canWrite()) {
      flags = flags or Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
    }
    val mime = if (file.isDirectory) {
      Document.MIME_TYPE_DIR
    } else {
      val ext = file.extension.lowercase()
      MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
    cursor.newRow().apply {
      add(Document.COLUMN_DOCUMENT_ID, docId)
      add(Document.COLUMN_DISPLAY_NAME, if (file == baseDir) "TitanCode" else file.name)
      add(Document.COLUMN_SIZE, if (file.isDirectory) 0L else file.length())
      add(Document.COLUMN_MIME_TYPE, mime)
      add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
      add(Document.COLUMN_FLAGS, flags)
    }
  }

  companion object {
    const val ROOT_ID = "titancode_projects"
    const val ROOT_DOC_ID = "titancode_root"

    private val DEFAULT_ROOT_PROJECTION = arrayOf(
      Root.COLUMN_ROOT_ID,
      Root.COLUMN_SUMMARY,
      Root.COLUMN_FLAGS,
      Root.COLUMN_TITLE,
      Root.COLUMN_DOCUMENT_ID,
      Root.COLUMN_MIME_TYPES,
      Root.COLUMN_AVAILABLE_BYTES,
      Root.COLUMN_ICON,
    )

    private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
      Document.COLUMN_DOCUMENT_ID,
      Document.COLUMN_DISPLAY_NAME,
      Document.COLUMN_SIZE,
      Document.COLUMN_MIME_TYPE,
      Document.COLUMN_LAST_MODIFIED,
      Document.COLUMN_FLAGS,
    )
  }
}
