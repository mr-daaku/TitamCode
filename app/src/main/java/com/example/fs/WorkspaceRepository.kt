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

class WorkspaceRepository(private val context: Context) {

  val workspaceRoot: File = File(context.filesDir, "titancode_workspace")
  private val baselineDir: File = File(context.filesDir, "titancode_baseline")

  suspend fun ensureSeededWorkspace() = withContext(Dispatchers.IO) {
    if (!workspaceRoot.exists()) {
      workspaceRoot.mkdirs()
    }
    if (workspaceRoot.listFiles().isNullOrEmpty()) {
      seedDefaultFiles(workspaceRoot)
      syncBaselineFromWorkspace()
    } else if (!baselineDir.exists()) {
      syncBaselineFromWorkspace()
    }
  }

  private fun seedDefaultFiles(root: File) {
    writeSeed(
      root,
      "index.html",
      """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>TitanCode Starter</title>
  <link rel="stylesheet" href="src/styles.css" />
</head>
<body>
  <main class="card">
    <span class="badge">TitanCode v0.1.0</span>
    <h1>Hello from Mobile IDE</h1>
    <p id="status">Tap Run to preview HTML or execute JavaScript.</p>
    <button id="btn">Run Counter: 0</button>
  </main>
  <script src="src/app.js"></script>
</body>
</html>
""",
    )
    writeSeed(
      root,
      "src/app.js",
      """// TitanCode JavaScript Demo
const appName = "TitanCode";
let clicks = 0;

function formatGreeting(name, count) {
  return `${'$'}{name} active — clicks: ${'$'}{count}`;
}

function initDemo() {
  const numbers = [1, 2, 3, 5, 8, 13];
  const doubled = numbers.map((n) => n * 2);
  console.log("Fibonacci x2:", doubled.join(", "));
  console.log(formatGreeting(appName, clicks));

  if (typeof document !== "undefined") {
    const btn = document.getElementById("btn");
    const status = document.getElementById("status");
    if (btn && status) {
      btn.addEventListener("click", () => {
        clicks += 1;
        btn.textContent = `Run Counter: ${'$'}{clicks}`;
        status.textContent = formatGreeting(appName, clicks);
      });
    }
  }
}

initDemo();
""",
    )
    writeSeed(
      root,
      "src/styles.css",
      """/* TitanCode Dark+ Inspired Card Styles */
:root {
  --accent: #007acc;
  --bg: #1e1e1e;
  --surface: #252526;
  --text: #d4d4d4;
}

body {
  margin: 0;
  min-height: 100vh;
  display: grid;
  place-items: center;
  background: var(--bg);
  color: var(--text);
  font-family: system-ui, -apple-system, sans-serif;
}

.card {
  width: min(88vw, 420px);
  padding: 24px;
  border-radius: 12px;
  background: var(--surface);
  border: 1px solid #3c3c3c;
}

.badge {
  display: inline-block;
  padding: 4px 10px;
  border-radius: 999px;
  background: var(--accent);
  color: #ffffff;
  font-size: 12px;
  font-weight: 600;
}

button {
  margin-top: 12px;
  padding: 10px 16px;
  border: none;
  border-radius: 6px;
  background: var(--accent);
  color: #ffffff;
  font-weight: 600;
}
""",
    )
    writeSeed(
      root,
      "scripts/hello.py",
      """# TitanCode Python Sample
from dataclasses import dataclass


@dataclass
class WorkspaceStats:
    name: str
    files: int
    ready: bool = True


def summarize(stats: WorkspaceStats) -> str:
    # TODO: wire remote terminal python execution
    status = "READY" if stats.ready else "IDLE"
    return f"[{status}] {stats.name} ({stats.files} files)"


if __name__ == "__main__":
    print(summarize(WorkspaceStats("TitanCode", 6)))
""",
    )
    writeSeed(
      root,
      "package.json",
      """{
  "name": "titancode-starter",
  "version": "0.1.0",
  "private": true,
  "scripts": {
    "preview": "open index.html",
    "start": "node src/app.js"
  }
}
""",
    )
    writeSeed(
      root,
      "README.md",
      """# TitanCode Workspace

Welcome to **TitanCode**, a VS Code-inspired code editor for Android.

## Quick Tips
- Tap the **Explorer** icon to create, rename, duplicate, or import/export ZIP archives.
- Open the **Command Palette** (`⌘P` icon) to jump between files, commands, and symbols.
- Drag the **Bottom Panel** up to use the **Terminal** (PTY WebSocket or Local `/system/bin/sh`).
- Tap **Run** in the top bar to preview `index.html` or run `src/app.js` directly.
""",
    )
  }

  private fun writeSeed(root: File, relativePath: String, content: String) {
    val target = File(root, relativePath)
    target.parentFile?.mkdirs()
    target.writeText(content)
  }

  fun syncBaselineFromWorkspace() {
    baselineDir.deleteRecursively()
    baselineDir.mkdirs()
    workspaceRoot.copyRecursively(baselineDir, overwrite = true)
  }

  suspend fun listAllNodes(): List<FsNode> = withContext(Dispatchers.IO) {
    if (!workspaceRoot.exists()) return@withContext emptyList()
    val result = mutableListOf<FsNode>()
    fun walk(dir: File, depth: Int) {
      val children = dir.listFiles()?.sortedWith(
        compareBy<File>({ !it.isDirectory }, { it.name.lowercase() })
      ) ?: return
      for (file in children) {
        val rel = file.relativeTo(workspaceRoot).path.replace(File.separatorChar, '/')
        result.add(
          FsNode(
            path = rel,
            name = file.name,
            isDirectory = file.isDirectory,
            sizeBytes = if (file.isDirectory) 0L else file.length(),
            lastModified = file.lastModified(),
            depth = depth,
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

  suspend fun createFile(parentDirPath: String, fileName: String): FsNode = withContext(Dispatchers.IO) {
    val cleanName = fileName.trim().trim('/')
    require(cleanName.isNotEmpty()) { "File name cannot be empty" }
    val rel = if (parentDirPath.isBlank()) cleanName else "$parentDirPath/$cleanName"
    val target = resolveSafe(rel)
    target.parentFile?.mkdirs()
    if (!target.exists()) target.writeText("")
    FsNode(rel, target.name, false, target.length(), target.lastModified())
  }

  suspend fun createFolder(parentDirPath: String, folderName: String): FsNode = withContext(Dispatchers.IO) {
    val cleanName = folderName.trim().trim('/')
    require(cleanName.isNotEmpty()) { "Folder name cannot be empty" }
    val rel = if (parentDirPath.isBlank()) cleanName else "$parentDirPath/$cleanName"
    val target = resolveSafe(rel)
    target.mkdirs()
    FsNode(rel, target.name, true, 0L, target.lastModified())
  }

  suspend fun rename(relativePath: String, newName: String): String = withContext(Dispatchers.IO) {
    val cleanName = newName.trim().trim('/')
    require(cleanName.isNotEmpty() && !cleanName.contains('/')) { "Invalid name" }
    val src = resolveSafe(relativePath)
    val dst = File(src.parentFile ?: workspaceRoot, cleanName)
    src.renameTo(dst)
    dst.relativeTo(workspaceRoot).path.replace(File.separatorChar, '/')
  }

  suspend fun duplicate(relativePath: String): FsNode = withContext(Dispatchers.IO) {
    val src = resolveSafe(relativePath)
    val base = src.nameWithoutExtension
    val ext = src.extension
    var idx = 1
    var candidate: File
    do {
      val suffix = if (idx == 1) "_copy" else "_copy$idx"
      val newName = if (ext.isEmpty()) "$base$suffix" else "$base$suffix.$ext"
      candidate = File(src.parentFile ?: workspaceRoot, newName)
      idx++
    } while (candidate.exists())
    if (src.isDirectory) {
      src.copyRecursively(candidate, overwrite = false)
    } else {
      src.copyTo(candidate, overwrite = false)
    }
    val rel = candidate.relativeTo(workspaceRoot).path.replace(File.separatorChar, '/')
    FsNode(rel, candidate.name, candidate.isDirectory, candidate.length(), candidate.lastModified())
  }

  suspend fun delete(relativePath: String) = withContext(Dispatchers.IO) {
    val target = resolveSafe(relativePath)
    if (target.exists()) {
      target.deleteRecursively()
    }
  }

  suspend fun move(sourcePath: String, targetFolderPath: String): String = withContext(Dispatchers.IO) {
    val src = resolveSafe(sourcePath)
    val targetDir = if (targetFolderPath.isBlank()) workspaceRoot else resolveSafe(targetFolderPath)
    if (!targetDir.exists()) targetDir.mkdirs()
    val dst = File(targetDir, src.name)
    if (src.canonicalPath != dst.canonicalPath && !dst.canonicalPath.startsWith(src.canonicalPath + File.separator)) {
      if (src.isDirectory) {
        src.copyRecursively(dst, overwrite = true)
        src.deleteRecursively()
      } else {
        src.copyTo(dst, overwrite = true)
        src.delete()
      }
    }
    dst.relativeTo(workspaceRoot).path.replace(File.separatorChar, '/')
  }

  suspend fun importZip(uri: Uri): Int = withContext(Dispatchers.IO) {
    var count = 0
    val rootCanonical = workspaceRoot.canonicalPath
    context.contentResolver.openInputStream(uri)?.use { input ->
      ZipInputStream(BufferedInputStream(input)).use { zis ->
        var entry: ZipEntry? = zis.nextEntry
        while (entry != null) {
          val outFile = File(workspaceRoot, entry.name)
          val canonical = outFile.canonicalPath
          if (canonical.startsWith(rootCanonical + File.separator)) {
            if (entry.isDirectory) {
              outFile.mkdirs()
            } else {
              outFile.parentFile?.mkdirs()
              outFile.outputStream().use { out -> zis.copyTo(out) }
              count++
            }
          }
          zis.closeEntry()
          entry = zis.nextEntry
        }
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
}
