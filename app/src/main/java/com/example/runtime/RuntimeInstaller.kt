package com.example.runtime

import android.content.Context
import android.os.StatFs
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

data class RuntimeMetadata(
  val rootfsVersion: String,
  val sha256: String,
  val installedAt: Long,
  val noSeccomp: Boolean = false,
  val pwshAvailable: Boolean = true,
  val pwshError: String? = null,
  val lastProotError: String? = null,
)

data class SelfTestCheck(
  val id: String,
  val label: String,
  val passed: Boolean,
  val output: String,
  val advice: String? = null,
)

data class InstallProgress(
  val phase: String,
  val bytesExtracted: Long,
  val totalBytes: Long,
  val currentFile: String,
  val entriesCompleted: Int,
  val etaSeconds: Long? = null,
  val resumable: Boolean = false,
) {
  val fraction: Float
    get() = if (totalBytes > 0L) (bytesExtracted.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

sealed interface RuntimeState {
  data object NotInstalled : RuntimeState
  data object MissingArtifacts : RuntimeState
  data class Installing(val progress: InstallProgress) : RuntimeState
  data class Installed(val metadata: RuntimeMetadata) : RuntimeState
  data class Failed(val message: String, val advice: String, val canResume: Boolean) : RuntimeState
}

/**
 * Atomic, resumable, SHA-256-verified Debian rootfs installer & self-tester (Section 4.3, T01-T03).
 * Uses Apache commons-compress + xz with strict path-traversal and symlink-escape protection.
 * Preserves /workspace, /root, /home, and /usr/local/lib/titan-user across runtime upgrades.
 */
class RuntimeInstaller(
  private val context: Context? = null,
  private val rootfsParentDir: File = context?.let { File(it.filesDir, "rootfs") }
    ?: error("Provide either context or rootfsParentDir"),
  private val nativeLibDir: File = context?.applicationInfo?.nativeLibraryDir?.let { File(it) }
    ?: File(rootfsParentDir, "native"),
) {
  val debianDir: File get() = File(rootfsParentDir, "debian")
  val metadataFile: File get() = File(rootfsParentDir, "runtime.json")
  private val checkpointFile: File get() = File(rootfsParentDir, ".install_checkpoint.json")

  private val cancelFlag = AtomicBoolean(false)

  private val _state = MutableStateFlow(computeInitialState())
  val state: StateFlow<RuntimeState> = _state.asStateFlow()

  private val preservedPaths = listOf("workspace", "root", "home", "usr/local/lib/titan-user")

  fun prootBinaryFile(): File = File(nativeLibDir, "libproot.so")
  fun loaderBinaryFile(): File = File(nativeLibDir, "libproot-loader.so")

  fun hasNativeBinaries(): Boolean =
    prootBinaryFile().exists() && loaderBinaryFile().exists() && TitanPtyNative.isNativeAvailable

  fun hasBundledRootfsAsset(): Boolean {
    val ctx = context ?: return false
    return runCatching {
      ctx.assets.list("rootfs")?.any { it.endsWith(".tar.xz") || it.endsWith(".tar.gz") || it.endsWith(".tar") } == true
    }.getOrDefault(false)
  }

  fun computeInitialState(): RuntimeState {
    val meta = readMetadata()
    if (meta != null && debianDir.exists() && File(debianDir, "bin").exists()) {
      return RuntimeState.Installed(meta)
    }
    return if (hasBundledRootfsAsset()) RuntimeState.NotInstalled else RuntimeState.MissingArtifacts
  }

  fun readMetadata(): RuntimeMetadata? {
    if (!metadataFile.exists()) return null
    return runCatching {
      val obj = JSONObject(metadataFile.readText())
      RuntimeMetadata(
        rootfsVersion = obj.getString("rootfsVersion"),
        sha256 = obj.optString("sha256", ""),
        installedAt = obj.optLong("installedAt", 0L),
        noSeccomp = obj.optBoolean("noSeccomp", false),
        pwshAvailable = obj.optBoolean("pwshAvailable", true),
        pwshError = obj.optString("pwshError", "").takeIf { it.isNotBlank() },
        lastProotError = obj.optString("lastProotError", "").takeIf { it.isNotBlank() },
      )
    }.getOrNull()
  }

  fun saveMetadata(meta: RuntimeMetadata) {
    rootfsParentDir.mkdirs()
    val obj = JSONObject()
      .put("rootfsVersion", meta.rootfsVersion)
      .put("sha256", meta.sha256)
      .put("installedAt", meta.installedAt)
      .put("noSeccomp", meta.noSeccomp)
      .put("pwshAvailable", meta.pwshAvailable)
      .put("pwshError", meta.pwshError ?: "")
      .put("lastProotError", meta.lastProotError ?: "")
    metadataFile.writeText(obj.toString(2))
    if (debianDir.exists()) {
      _state.value = RuntimeState.Installed(meta)
    }
  }

  fun hasPendingResume(): Boolean = checkpointFile.exists()

  fun cancel() {
    cancelFlag.set(true)
  }

  fun freeSpaceBytes(): Long = runCatching {
    rootfsParentDir.mkdirs()
    val stat = StatFs(rootfsParentDir.absolutePath)
    stat.availableBytes
  }.getOrDefault(rootfsParentDir.usableSpace)

  /**
   * Checks free disk space: requires >= 2.5x archive size (Section 4.3).
   */
  fun hasEnoughSpace(archiveSizeBytes: Long, availableBytes: Long = freeSpaceBytes()): Boolean =
    availableBytes >= (archiveSizeBytes * 2.5).toLong()

  suspend fun installFromBundledAsset(
    resume: Boolean = false,
    onProgress: (InstallProgress) -> Unit = {},
  ): Result<RuntimeMetadata> = withContext(Dispatchers.IO) {
    val ctx = context ?: return@withContext Result.failure(IllegalStateException("Context required for asset install"))
    val entries = runCatching { ctx.assets.list("rootfs").orEmpty().toList() }.getOrDefault(emptyList())
    val assetName = entries.firstOrNull {
      it.endsWith(".tar.xz") || it.endsWith(".tar.gz") || it.endsWith(".tar")
    } ?: return@withContext Result.failure(IllegalStateException("No bundled rootfs archive in assets/rootfs/"))

    val shaAssetName = entries.firstOrNull { it == "$assetName.sha256" || it == "rootfs.sha256" }
    val expectedSha = shaAssetName?.let { name ->
      runCatching {
        ctx.assets.open("rootfs/$name").bufferedReader().use { it.readText().trim().split(Regex("\\s+")).firstOrNull().orEmpty() }
      }.getOrDefault("")
    }.orEmpty()

    val tempArchive = File(ctx.cacheDir, assetName)
    try {
      ctx.assets.open("rootfs/$assetName").use { input ->
        tempArchive.outputStream().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
      }
      val version = assetName
        .removeSuffix(".tar.xz")
        .removeSuffix(".tar.gz")
        .removeSuffix(".tar")
      installFromArchive(
        archiveFile = tempArchive,
        version = version,
        expectedSha256 = expectedSha,
        resume = resume,
        onProgress = onProgress,
      )
    } catch (e: Exception) {
      Result.failure(e)
    } finally {
      tempArchive.delete()
    }
  }

  /**
   * Installs or resumes extracting a rootfs archive atomically into `.tmp-<version>`, then
   * renames to `debian` while preserving user data directories.
   */
  suspend fun installFromArchive(
    archiveFile: File,
    version: String,
    expectedSha256: String,
    resume: Boolean = false,
    onProgress: (InstallProgress) -> Unit = {},
  ): Result<RuntimeMetadata> = withContext(Dispatchers.IO) {
    cancelFlag.set(false)
    rootfsParentDir.mkdirs()

    if (!archiveFile.exists()) {
      val msg = "Rootfs archive not found: ${archiveFile.name}"
      _state.value = RuntimeState.Failed(msg, "Re-download or rebuild with scripts/build-rootfs.sh.", canResume = false)
      return@withContext Result.failure(IllegalStateException(msg))
    }

    val archiveSize = archiveFile.length()
    if (!hasEnoughSpace(archiveSize)) {
      val needMb = ((archiveSize * 2.5) / (1024 * 1024)).toInt()
      val haveMb = (freeSpaceBytes() / (1024 * 1024)).toInt()
      val msg = "Not enough free storage (need ~${needMb} MB, have ${haveMb} MB)."
      _state.value = RuntimeState.Failed(msg, "Free up storage space and tap Retry.", canResume = false)
      return@withContext Result.failure(IllegalStateException(msg))
    }

    // Verify SHA-256 before extraction
    val verifyProgress = InstallProgress("Verifying SHA-256 checksum…", 0L, archiveSize, archiveFile.name, 0)
    _state.value = RuntimeState.Installing(verifyProgress)
    onProgress(verifyProgress)

    val actualSha = computeSha256(archiveFile)
    if (expectedSha256.isNotBlank() && !actualSha.equals(expectedSha256, ignoreCase = true)) {
      val msg = "SHA-256 mismatch! Expected ${expectedSha256.take(12)}…, got ${actualSha.take(12)}…."
      _state.value = RuntimeState.Failed(msg, "Archive may be corrupted or tampered with. Do not install.", canResume = false)
      return@withContext Result.failure(SecurityException(msg))
    }

    val tmpDir = File(rootfsParentDir, ".tmp-$version")
    val skipEntries = if (resume && checkpointFile.exists()) {
      runCatching {
        val cp = JSONObject(checkpointFile.readText())
        if (cp.optString("version") == version) cp.optInt("entries", 0) else 0
      }.getOrDefault(0)
    } else {
      tmpDir.deleteRecursively()
      0
    }
    tmpDir.mkdirs()

    val startMs = System.currentTimeMillis()
    try {
      val extractedCount = extractTarSafely(
        archiveStream = openCompressedStream(archiveFile),
        targetRoot = tmpDir,
        skipFirstEntries = skipEntries,
        isCancelled = { cancelFlag.get() },
        onEntry = { entryIdx, bytesSoFar, entryName ->
          if (entryIdx % 25 == 0) {
            saveCheckpoint(version, entryIdx, bytesSoFar)
          }
          val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(1L)
          val rate = (bytesSoFar / elapsedSec).coerceAtLeast(1L)
          val estTotal = (archiveSize * 3L).coerceAtLeast(bytesSoFar + 1L)
          val eta = ((estTotal - bytesSoFar) / rate).coerceAtLeast(0L)
          val p = InstallProgress("Extracting Debian runtime…", bytesSoFar, estTotal, entryName, entryIdx, eta, resumable = true)
          _state.value = RuntimeState.Installing(p)
          onProgress(p)
        },
      )

      if (cancelFlag.get()) {
        saveCheckpoint(version, extractedCount, 0L)
        _state.value = RuntimeState.Failed(
          "Installation paused.",
          "Tap Resume to continue extracting where it left off.",
          canResume = true,
        )
        return@withContext Result.failure(InterruptedException("Cancelled by user"))
      }

      // Preserve user data on upgrade before atomic swap
      if (debianDir.exists()) {
        preservedPaths.forEach { rel ->
          val oldUserDir = File(debianDir, rel)
          val newUserDir = File(tmpDir, rel)
          if (oldUserDir.exists() && oldUserDir.isDirectory) {
            newUserDir.parentFile?.mkdirs()
            if (!newUserDir.exists()) {
              oldUserDir.copyRecursively(newUserDir, overwrite = false)
            }
          }
        }
        val backupOld = File(rootfsParentDir, ".old-${System.currentTimeMillis()}")
        debianDir.renameTo(backupOld)
        if (!tmpDir.renameTo(debianDir)) {
          backupOld.renameTo(debianDir)
          error("Failed atomic rename to ${debianDir.absolutePath}")
        }
        backupOld.deleteRecursively()
      } else {
        if (!tmpDir.renameTo(debianDir)) {
          error("Failed atomic rename to ${debianDir.absolutePath}")
        }
      }

      checkpointFile.delete()
      val meta = RuntimeMetadata(
        rootfsVersion = version,
        sha256 = actualSha,
        installedAt = System.currentTimeMillis(),
      )
      saveMetadata(meta)
      _state.value = RuntimeState.Installed(meta)
      Result.success(meta)
    } catch (se: SecurityException) {
      tmpDir.deleteRecursively()
      checkpointFile.delete()
      _state.value = RuntimeState.Failed(
        "Security error: ${se.message}",
        "Archive rejected because it attempted to escape the rootfs folder.",
        canResume = false,
      )
      Result.failure(se)
    } catch (e: Exception) {
      _state.value = RuntimeState.Failed(
        "Extraction failed: ${e.message ?: "unknown error"}",
        "Check free storage and tap Resume or Repair.",
        canResume = tmpDir.exists(),
      )
      Result.failure(e)
    }
  }

  /**
   * Resets the entire runtime (requires typed confirmation in UI).
   */
  suspend fun resetRuntime(deleteUserData: Boolean = false) = withContext(Dispatchers.IO) {
    checkpointFile.delete()
    metadataFile.delete()
    rootfsParentDir.listFiles()?.forEach { child ->
      if (deleteUserData || child.name != "debian") {
        child.deleteRecursively()
      } else {
        child.listFiles()?.forEach { entry ->
          if (entry.name !in setOf("workspace", "root", "home")) {
            entry.deleteRecursively()
          }
        }
      }
    }
    _state.value = computeInitialState()
  }

  private fun saveCheckpoint(version: String, entries: Int, bytes: Long) {
    runCatching {
      checkpointFile.writeText(
        JSONObject()
          .put("version", version)
          .put("entries", entries)
          .put("bytes", bytes)
          .toString()
      )
    }
  }

  private fun openCompressedStream(file: File): InputStream {
    val bis = BufferedInputStream(file.inputStream())
    val name = file.name.lowercase()
    return when {
      name.endsWith(".tar.xz") || name.endsWith(".txz") -> XZCompressorInputStream(bis)
      name.endsWith(".tar.gz") || name.endsWith(".tgz") -> GzipCompressorInputStream(bis)
      else -> bis
    }
  }

  companion object {
    fun computeSha256(file: File): String {
      val md = MessageDigest.getInstance("SHA-256")
      file.inputStream().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
          val n = input.read(buf)
          if (n <= 0) break
          md.update(buf, 0, n)
        }
      }
      return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Validates that a tar/zip entry name cannot escape targetRoot (T02).
     */
    fun resolveSafeTarTarget(targetRoot: File, entryName: String): File {
      val normalized = entryName.replace('\\', '/')
      if (normalized.startsWith("/") || normalized.contains("\u0000")) {
        throw SecurityException("Absolute or null path rejected: $entryName")
      }
      val segments = normalized.split('/')
      if (segments.any { it == ".." }) {
        throw SecurityException("Parent traversal rejected: $entryName")
      }
      val cleaned = segments.filter { it.isNotEmpty() && it != "." }.joinToString("/")
      val canonicalRoot = targetRoot.canonicalFile
      val target = File(canonicalRoot, cleaned).canonicalFile
      if (cleaned.isNotEmpty() && target != canonicalRoot && !target.path.startsWith(canonicalRoot.path + File.separator)) {
        throw SecurityException("Entry escapes target root: $entryName")
      }
      return target
    }

    /**
     * Validates that a symlink target stays within targetRoot (or relative without escaping root) (T02).
     */
    fun validateSymlinkTarget(targetRoot: File, linkFile: File, linkTarget: String) {
      if (linkTarget.contains("\u0000")) throw SecurityException("Null in symlink target")
      if (linkTarget.startsWith("/")) {
        // Inside a rootfs, absolute symlinks like /usr/bin/python3 -> python3.13 are valid if kept inside rootfs;
        // ensure they never contain traversal escaping /.
        if (linkTarget.split('/').any { it == ".." }) {
          throw SecurityException("Symlink traversal rejected: $linkTarget")
        }
        return
      }
      val canonicalRoot = targetRoot.canonicalFile
      val resolved = File(linkFile.parentFile ?: canonicalRoot, linkTarget).canonicalFile
      if (resolved != canonicalRoot && !resolved.path.startsWith(canonicalRoot.path + File.separator)) {
        throw SecurityException("Relative symlink escapes rootfs: ${linkFile.name} -> $linkTarget")
      }
    }

    /**
     * Extracts a TAR stream using Apache commons-compress handling files, dirs, symlinks, hardlinks,
     * POSIX modes, path-traversal protection, and resumable skip counts (T01, T02, T03).
     */
    fun extractTarSafely(
      archiveStream: InputStream,
      targetRoot: File,
      skipFirstEntries: Int = 0,
      isCancelled: () -> Boolean = { false },
      onEntry: (entryIdx: Int, bytesExtracted: Long, name: String) -> Unit = { _, _, _ -> },
    ): Int {
      targetRoot.mkdirs()
      var count = 0
      var bytesExtracted = 0L

      TarArchiveInputStream(archiveStream).use { tis ->
        var entry: TarArchiveEntry? = tis.nextEntry
        while (entry != null) {
          if (isCancelled()) return count
          count++
          if (count <= skipFirstEntries) {
            entry = tis.nextEntry
            continue
          }

          val rawName = entry.name.trimStart('.').trimStart('/').let {
            if (entry.name.startsWith("./")) entry.name.removePrefix("./") else entry.name
          }
          if (rawName.isEmpty() || rawName == ".") {
            entry = tis.nextEntry
            continue
          }
          val outFile = resolveSafeTarTarget(targetRoot, rawName)
          when {
            entry.isDirectory -> {
              outFile.mkdirs()
              applyModeQuiet(outFile, entry.mode)
            }
            entry.isSymbolicLink -> {
              validateSymlinkTarget(targetRoot, outFile, entry.linkName)
              outFile.parentFile?.mkdirs()
              if (outFile.exists()) outFile.delete()
              createSymlinkSafe(entry.linkName, outFile)
            }
            entry.isLink -> {
              val linkSrc = resolveSafeTarTarget(targetRoot, entry.linkName.removePrefix("./"))
              outFile.parentFile?.mkdirs()
              if (outFile.exists()) outFile.delete()
              if (linkSrc.exists() && linkSrc.isFile) {
                linkSrc.copyTo(outFile, overwrite = true)
                applyModeQuiet(outFile, entry.mode)
              } else {
                createSymlinkSafe(linkSrc.relativeTo(outFile.parentFile ?: targetRoot).path, outFile)
              }
            }
            else -> {
              outFile.parentFile?.mkdirs()
              outFile.outputStream().use { out ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                  val n = tis.read(buf)
                  if (n <= 0) break
                  out.write(buf, 0, n)
                  bytesExtracted += n
                }
              }
              applyModeQuiet(outFile, entry.mode)
            }
          }
          onEntry(count, bytesExtracted, rawName)
          entry = tis.nextEntry
        }
      }
      return count
    }

    private fun createSymlinkSafe(target: String, linkFile: File) {
      try {
        Os.symlink(target, linkFile.absolutePath)
      } catch (_: Throwable) {
        // JVM unit-test fallback where android.system.Os is stubbed
        try {
          java.nio.file.Files.createSymbolicLink(linkFile.toPath(), java.nio.file.Paths.get(target))
        } catch (_: Throwable) {
          linkFile.writeText("#symlink:$target")
        }
      }
    }

    private fun applyModeQuiet(file: File, mode: Int) {
      if (mode <= 0) return
      try {
        Os.chmod(file.absolutePath, mode and 0xFFF)
      } catch (_: Throwable) {
        runCatching {
          val ownerExec = (mode and 0b001_000_000) != 0
          file.setExecutable(ownerExec, false)
        }
      }
    }
  }
}
