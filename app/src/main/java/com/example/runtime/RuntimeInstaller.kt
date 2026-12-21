package com.example.runtime

import android.content.Context
import android.os.Build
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
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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

data class BundledRootfsPlan(
  val assetParts: List<String>,
  val outputArchiveName: String,
  val version: String,
  val shaAssetName: String?,
  val isSplit: Boolean,
)

sealed interface RuntimeState {
  data object NotInstalled : RuntimeState
  data object MissingArtifacts : RuntimeState
  data class Installing(val progress: InstallProgress) : RuntimeState
  data class Installed(val metadata: RuntimeMetadata) : RuntimeState
  data class Failed(val message: String, val advice: String, val canResume: Boolean) : RuntimeState
}

/**
 * Atomic, resumable, SHA-256-verified Debian rootfs installer & self-tester (Section 4.3, T01-T03).
 * Supports both single archives (debian-trixie-arm64.tar.xz) and split parts (rootfs.tar.xz.part-aa, ...).
 * Logs every step to filesDir/logs/runtime-install.log and persists the last error for Runtime Doctor.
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
  private val lastErrorFile: File get() = File(rootfsParentDir, "last_install_error.txt")

  val logDir: File get() = File(context?.filesDir ?: rootfsParentDir, "logs")
  val installLogFile: File get() = File(logDir, "runtime-install.log")

  private val cancelFlag = AtomicBoolean(false)
  private val installingGuard = AtomicBoolean(false)
  private val logLock = Any()

  private val _installLogs = MutableStateFlow(loadRecentLogLines())
  val installLogs: StateFlow<List<String>> = _installLogs.asStateFlow()

  private val _state = MutableStateFlow(computeInitialState())
  val state: StateFlow<RuntimeState> = _state.asStateFlow()

  private val preservedPaths = listOf("workspace", "root", "home", "usr/local/lib/titan-user")

  fun prootBinaryFile(): File = File(nativeLibDir, "libproot.so")
  fun loaderBinaryFile(): File = File(nativeLibDir, "libproot-loader.so")

  fun hasNativeBinaries(): Boolean =
    prootBinaryFile().exists() && loaderBinaryFile().exists() && TitanPtyNative.isNativeAvailable

  fun isInstalling(): Boolean = installingGuard.get()

  private fun loadRecentLogLines(maxLines: Int = MAX_MEMORY_LOG_LINES): List<String> = runCatching {
    if (!installLogFile.exists()) return emptyList()
    installLogFile.readLines().takeLast(maxLines)
  }.getOrDefault(emptyList())

  fun appendLog(message: String) {
    val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
    val line = "[$stamp] $message"
    synchronized(logLock) {
      runCatching {
        logDir.mkdirs()
        if (installLogFile.exists() && installLogFile.length() > MAX_LOG_FILE_BYTES) {
          val kept = installLogFile.readLines().takeLast(400)
          installLogFile.writeText(kept.joinToString("\n") + "\n")
        }
        installLogFile.appendText(line + "\n")
      }
      val updated = (_installLogs.value + line).takeLast(MAX_MEMORY_LOG_LINES)
      _installLogs.value = updated
    }
  }

  fun readInstallLogText(): String = synchronized(logLock) {
    if (!installLogFile.exists()) {
      return "No runtime install log recorded yet.\nExpected log file: ${installLogFile.absolutePath}"
    }
    runCatching { installLogFile.readText() }
      .getOrElse { "Failed to read ${installLogFile.absolutePath}: ${it.message}" }
  }

  fun readLastInstallError(): String? = runCatching {
    if (!lastErrorFile.exists()) return null
    lastErrorFile.readText().trim().takeIf { it.isNotEmpty() }
  }.getOrNull()

  private fun saveLastInstallError(detail: String) {
    runCatching {
      rootfsParentDir.mkdirs()
      lastErrorFile.writeText(detail)
    }
  }

  private fun clearLastInstallError() {
    runCatching { lastErrorFile.delete() }
  }

  fun listRootfsAssetEntries(): List<String> {
    val ctx = context ?: return emptyList()
    return runCatching { ctx.assets.list("rootfs").orEmpty().sorted() }
      .onFailure { appendLog("assets.list(\"rootfs\") failed: ${it::class.java.simpleName}: ${it.message}") }
      .getOrDefault(emptyList())
  }

  fun resolveBundledAssetPlan(): BundledRootfsPlan? {
    val entries = listRootfsAssetEntries()
    if (entries.isEmpty()) return null

    // 1. Prefer split parts if present (e.g. rootfs.tar.xz.part-aa, debian-trixie-arm64.tar.xz.part-aa)
    val partFiles = entries.filter { name ->
      val lower = name.lowercase(Locale.US)
      lower.contains(".part-") && !lower.endsWith(".sha256")
    }.sorted()

    if (partFiles.isNotEmpty()) {
      val baseArchive = partFiles.first().substringBefore(".part-")
      val matchedParts = partFiles.filter { it.substringBefore(".part-") == baseArchive }.sorted()
      val shaAsset = entries.firstOrNull { it == "$baseArchive.sha256" || it == "rootfs.sha256" }
      val version = stripArchiveExtensions(baseArchive)
      return BundledRootfsPlan(
        assetParts = matchedParts,
        outputArchiveName = baseArchive,
        version = version,
        shaAssetName = shaAsset,
        isSplit = true,
      )
    }

    // 2. Single archive file
    val singleArchive = entries.firstOrNull { name ->
      val lower = name.lowercase(Locale.US)
      lower.endsWith(".tar.xz") || lower.endsWith(".txz") ||
        lower.endsWith(".tar.gz") || lower.endsWith(".tgz") || lower.endsWith(".tar")
    } ?: return null

    val shaAsset = entries.firstOrNull { it == "$singleArchive.sha256" || it == "rootfs.sha256" }
    return BundledRootfsPlan(
      assetParts = listOf(singleArchive),
      outputArchiveName = singleArchive,
      version = stripArchiveExtensions(singleArchive),
      shaAssetName = shaAsset,
      isSplit = false,
    )
  }

  private fun probeAssetLength(assetPath: String): Long {
    val ctx = context ?: return -1L
    return try {
      ctx.assets.openFd(assetPath).use { it.length }
    } catch (e: Exception) {
      appendLog("openFd($assetPath) unavailable (${e.message}); falling back to assets.open() stream")
      -1L
    }
  }

  fun bundledAssetSummary(): String {
    val plan = resolveBundledAssetPlan() ?: return "none"
    val totalBytes = plan.assetParts.map { probeAssetLengthQuiet("rootfs/$it") }.takeIf { it.all { sz -> sz > 0L } }?.sum()
    val sizeSuffix = totalBytes?.let { " (${it / (1024L * 1024L)} MB)" } ?: " (size unknown / compressed)"
    return if (plan.isSplit) {
      "${plan.outputArchiveName} — ${plan.assetParts.size} parts (${plan.assetParts.first()}..${plan.assetParts.last()})$sizeSuffix"
    } else {
      "${plan.outputArchiveName}$sizeSuffix"
    }
  }

  private fun probeAssetLengthQuiet(assetPath: String): Long {
    val ctx = context ?: return -1L
    return runCatching { ctx.assets.openFd(assetPath).use { it.length } }.getOrDefault(-1L)
  }

  fun hasBundledRootfsAsset(): Boolean = resolveBundledAssetPlan() != null

  fun computeInitialState(): RuntimeState {
    val meta = readMetadata()
    if (meta != null && debianDir.exists() && File(debianDir, "bin").exists()) {
      return RuntimeState.Installed(meta)
    }
    val prevErr = readLastInstallError()
    if (!prevErr.isNullOrBlank()) {
      return RuntimeState.Failed(
        message = prevErr.lineSequence().firstOrNull().orEmpty().ifBlank { prevErr },
        advice = "Open Runtime Doctor for full logs and tap 'Install runtime now'.",
        canResume = checkpointFile.exists(),
      )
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
    appendLog("Install cancellation requested by user.")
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
    if (!installingGuard.compareAndSet(false, true)) {
      val msg = "Runtime install is already running."
      appendLog(msg)
      return@withContext Result.failure(IllegalStateException(msg))
    }

    var tempArchive: File? = null
    try {
      cancelFlag.set(false)
      clearLastInstallError()
      appendLog("=== Starting bundled runtime install (resume=$resume) ===")
      appendLog("Device: SDK ${Build.VERSION.SDK_INT}, ABIs=${Build.SUPPORTED_ABIS?.joinToString(",")}")
      appendLog("Target rootfsParentDir: ${rootfsParentDir.absolutePath}")
      appendLog("Free storage: ${freeSpaceBytes() / (1024L * 1024L)} MB")

      val ctx = context ?: failWith("Context required for bundled asset install", "Internal error: context missing.")
      val entries = listRootfsAssetEntries()
      appendLog("assets/rootfs/ entries (${entries.size}): ${entries.joinToString(", ").ifBlank { "<empty>" }}")

      val plan = resolveBundledAssetPlan()
        ?: return@withContext failInstall(
          "No bundled rootfs archive found in assets/rootfs/ (entries: ${entries.ifEmpty { listOf("empty") }})",
          "Rebuild the APK with debian-trixie-arm64.tar.xz (or .part-aa...) in app/src/main/assets/rootfs/.",
        )

      appendLog("Resolved plan: output=${plan.outputArchiveName}, version=${plan.version}, split=${plan.isSplit}, parts=${plan.assetParts}")

      val expectedSha = plan.shaAssetName?.let { name ->
        runCatching {
          ctx.assets.open("rootfs/$name").bufferedReader().use {
            it.readText().trim().split(Regex("\\s+")).firstOrNull().orEmpty()
          }
        }.onFailure {
          appendLog("Warning: failed reading sha256 asset rootfs/$name: ${it.message}")
        }.getOrDefault("")
      }.orEmpty()
      appendLog("SHA-256 asset: ${plan.shaAssetName ?: "none"} (expected=${expectedSha.take(16).ifBlank { "<none>" }})")

      val partSizes = plan.assetParts.map { probeAssetLength("rootfs/$it") }
      val knownTotalBytes = if (partSizes.all { it > 0L }) partSizes.sum() else -1L
      appendLog("Estimated bundled archive bytes: ${if (knownTotalBytes > 0L) "$knownTotalBytes (${knownTotalBytes / (1024L * 1024L)} MB)" else "unknown (stream mode)"}")

      if (knownTotalBytes > 0L && !hasEnoughSpace(knownTotalBytes)) {
        val needMb = ((knownTotalBytes * 2.5) / (1024L * 1024L)).toInt()
        val haveMb = (freeSpaceBytes() / (1024L * 1024L)).toInt()
        return@withContext failInstall(
          "Not enough free storage (need ~${needMb} MB, have ${haveMb} MB).",
          "Free up storage space and tap 'Install runtime now'.",
        )
      }

      ctx.cacheDir.mkdirs()
      val outFile = File(ctx.cacheDir, plan.outputArchiveName)
      tempArchive = outFile
      if (outFile.exists()) outFile.delete()

      val copyStartMs = System.currentTimeMillis()
      var copiedBytes = 0L
      var lastEmitBytes = 0L
      val copyBuf = ByteArray(64 * 1024)

      FileOutputStream(outFile).use { output ->
        plan.assetParts.forEachIndexed { idx, partName ->
          val partLabel = if (plan.isSplit) "Joining part ${idx + 1}/${plan.assetParts.size}: $partName" else "Reading asset: $partName"
          appendLog("Opening asset rootfs/$partName via assets.open()…")
          val initProgress = InstallProgress(
            phase = if (plan.isSplit) "Joining split rootfs (${idx + 1}/${plan.assetParts.size})…" else "Reading bundled rootfs from APK…",
            bytesExtracted = copiedBytes,
            totalBytes = if (knownTotalBytes > 0L) knownTotalBytes else copiedBytes + 1L,
            currentFile = partName,
            entriesCompleted = 0,
          )
          _state.value = RuntimeState.Installing(initProgress)
          onProgress(initProgress)

          ctx.assets.open("rootfs/$partName").use { input ->
            while (true) {
              if (cancelFlag.get()) {
                val cancelledMsg = "Installation cancelled during asset copy."
                appendLog(cancelledMsg)
                _state.value = RuntimeState.Failed(cancelledMsg, "Tap 'Install runtime now' to try again.", canResume = false)
                return@withContext Result.failure(InterruptedException(cancelledMsg))
              }
              val n = input.read(copyBuf)
              if (n <= 0) break
              output.write(copyBuf, 0, n)
              copiedBytes += n
              if (copiedBytes - lastEmitBytes >= 512L * 1024L) {
                lastEmitBytes = copiedBytes
                val elapsedSec = ((System.currentTimeMillis() - copyStartMs) / 1000L).coerceAtLeast(1L)
                val rate = (copiedBytes / elapsedSec).coerceAtLeast(1L)
                val totalForUi = if (knownTotalBytes > 0L) knownTotalBytes else copiedBytes + 1L
                val eta = if (knownTotalBytes > copiedBytes) (knownTotalBytes - copiedBytes) / rate else null
                val p = InstallProgress(
                  phase = partLabel,
                  bytesExtracted = copiedBytes,
                  totalBytes = totalForUi,
                  currentFile = partName,
                  entriesCompleted = 0,
                  etaSeconds = eta,
                )
                _state.value = RuntimeState.Installing(p)
                onProgress(p)
              }
            }
          }
          appendLog("Finished reading rootfs/$partName (total copied=${copiedBytes / (1024L * 1024L)} MB)")
        }
      }

      val copySec = (System.currentTimeMillis() - copyStartMs) / 1000.0
      appendLog("Staged archive at ${outFile.absolutePath} (${outFile.length()} bytes) in ${"%.1f".format(Locale.US, copySec)}s")

      installFromArchiveInternal(
        archiveFile = outFile,
        version = plan.version,
        expectedSha256 = expectedSha,
        resume = resume,
        onProgress = onProgress,
      )
    } catch (t: Throwable) {
      val detail = formatThrowable(t)
      appendLog("FATAL in installFromBundledAsset: $detail")
      failInstall(
        message = "${t::class.java.simpleName}: ${t.message ?: "unexpected error"}",
        advice = "Tap 'Copy log' in Runtime Doctor to inspect the full stack trace, then retry.",
        fullDetail = detail,
        cause = t,
      )
    } finally {
      tempArchive?.let { f ->
        if (f.exists()) {
          runCatching { f.delete() }
          appendLog("Cleaned temp staged archive ${f.name}")
        }
      }
      installingGuard.set(false)
    }
  }

  private fun failWith(message: String, advice: String): Nothing {
    saveLastInstallError("$message\n$advice")
    _state.value = RuntimeState.Failed(message, advice, canResume = false)
    throw IllegalStateException(message)
  }

  private fun failInstall(
    message: String,
    advice: String,
    fullDetail: String = message,
    canResume: Boolean = false,
    cause: Throwable? = null,
  ): Result<RuntimeMetadata> {
    saveLastInstallError(fullDetail)
    _state.value = RuntimeState.Failed(message, advice, canResume = canResume)
    return Result.failure(cause ?: IllegalStateException(message))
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
    if (!installingGuard.compareAndSet(false, true)) {
      return@withContext Result.failure(IllegalStateException("Runtime install is already running."))
    }
    try {
      clearLastInstallError()
      installFromArchiveInternal(archiveFile, version, expectedSha256, resume, onProgress)
    } finally {
      installingGuard.set(false)
    }
  }

  private fun installFromArchiveInternal(
    archiveFile: File,
    version: String,
    expectedSha256: String,
    resume: Boolean,
    onProgress: (InstallProgress) -> Unit,
  ): Result<RuntimeMetadata> {
    cancelFlag.set(false)
    rootfsParentDir.mkdirs()

    if (!archiveFile.exists()) {
      val msg = "Rootfs archive not found: ${archiveFile.absolutePath}"
      appendLog("ERROR: $msg")
      return failInstall(msg, "Re-download or rebuild with scripts/build-rootfs.sh.")
    }

    val archiveSize = archiveFile.length()
    appendLog("Archive ready: ${archiveFile.name} (${archiveSize} bytes / ${archiveSize / (1024L * 1024L)} MB)")
    if (!hasEnoughSpace(archiveSize)) {
      val needMb = ((archiveSize * 2.5) / (1024L * 1024L)).toInt()
      val haveMb = (freeSpaceBytes() / (1024L * 1024L)).toInt()
      val msg = "Not enough free storage (need ~${needMb} MB, have ${haveMb} MB)."
      appendLog("ERROR: $msg")
      return failInstall(msg, "Free up storage space and tap 'Install runtime now'.")
    }

    // Verify SHA-256 before extraction
    val verifyProgress = InstallProgress("Verifying SHA-256 checksum…", 0L, archiveSize, archiveFile.name, 0)
    _state.value = RuntimeState.Installing(verifyProgress)
    onProgress(verifyProgress)
    appendLog("Computing SHA-256 of ${archiveFile.name}…")

    val actualSha = computeSha256(archiveFile)
    appendLog("Computed SHA-256: $actualSha")
    if (expectedSha256.isNotBlank() && !actualSha.equals(expectedSha256, ignoreCase = true)) {
      val msg = "SHA-256 mismatch! Expected ${expectedSha256.take(12)}…, got ${actualSha.take(12)}…."
      appendLog("ERROR: $msg (expected=$expectedSha256 actual=$actualSha)")
      return failInstall(msg, "Archive may be corrupted or tampered with. Rebuild the APK.", canResume = false, cause = SecurityException(msg))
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
    appendLog("Extracting into ${tmpDir.absolutePath} (skipFirstEntries=$skipEntries)…")

    val startMs = System.currentTimeMillis()
    var lastLogEntries = 0
    var lastUiEmitMs = 0L
    return try {
      val extractedCount = extractTarSafely(
        archiveStream = openCompressedStream(archiveFile),
        targetRoot = tmpDir,
        skipFirstEntries = skipEntries,
        isCancelled = { cancelFlag.get() },
        onEntry = { entryIdx, bytesSoFar, entryName ->
          if (entryIdx % 25 == 0) {
            saveCheckpoint(version, entryIdx, bytesSoFar)
          }
          if (entryIdx - lastLogEntries >= 2000) {
            lastLogEntries = entryIdx
            appendLog("Extracted $entryIdx entries (${bytesSoFar / (1024L * 1024L)} MB) — latest: $entryName")
          }
          val now = System.currentTimeMillis()
          if (now - lastUiEmitMs >= 120L || entryIdx <= 3) {
            lastUiEmitMs = now
            val elapsedSec = ((now - startMs) / 1000L).coerceAtLeast(1L)
            val rate = (bytesSoFar / elapsedSec).coerceAtLeast(1L)
            val estTotal = (archiveSize * 3L).coerceAtLeast(bytesSoFar + 1L)
            val eta = ((estTotal - bytesSoFar) / rate).coerceAtLeast(0L)
            val p = InstallProgress("Extracting Debian runtime…", bytesSoFar, estTotal, entryName, entryIdx, eta, resumable = true)
            _state.value = RuntimeState.Installing(p)
            onProgress(p)
          }
        },
      )

      if (cancelFlag.get()) {
        saveCheckpoint(version, extractedCount, 0L)
        appendLog("Extraction paused at entry $extractedCount")
        _state.value = RuntimeState.Failed(
          "Installation paused at entry $extractedCount.",
          "Tap 'Install runtime now' or Resume to continue.",
          canResume = true,
        )
        return Result.failure(InterruptedException("Cancelled by user"))
      }

      val extractSec = (System.currentTimeMillis() - startMs) / 1000.0
      appendLog("Extraction finished: $extractedCount entries in ${"%.1f".format(Locale.US, extractSec)}s")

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
      clearLastInstallError()
      val meta = RuntimeMetadata(
        rootfsVersion = version,
        sha256 = actualSha,
        installedAt = System.currentTimeMillis(),
      )
      saveMetadata(meta)
      _state.value = RuntimeState.Installed(meta)
      appendLog("=== Runtime install SUCCEEDED (version=$version, binExists=${File(debianDir, "bin").exists()}) ===")
      Result.success(meta)
    } catch (se: SecurityException) {
      tmpDir.deleteRecursively()
      checkpointFile.delete()
      val detail = formatThrowable(se)
      appendLog("SECURITY ERROR during extraction: $detail")
      failInstall(
        message = "Security error: ${se.message}",
        advice = "Archive rejected because it attempted to escape the rootfs folder.",
        fullDetail = detail,
        canResume = false,
        cause = se,
      )
    } catch (t: Throwable) {
      val detail = formatThrowable(t)
      appendLog("ERROR during extraction: $detail")
      failInstall(
        message = "Extraction failed: ${t::class.java.simpleName}: ${t.message ?: "unknown error"}",
        advice = "Check free storage, tap 'Copy log' for details, and retry.",
        fullDetail = detail,
        canResume = tmpDir.exists(),
        cause = t,
      )
    }
  }

  /**
   * Resets the entire runtime (requires typed confirmation in UI).
   */
  suspend fun resetRuntime(deleteUserData: Boolean = false) = withContext(Dispatchers.IO) {
    appendLog("Resetting runtime (deleteUserData=$deleteUserData)…")
    checkpointFile.delete()
    metadataFile.delete()
    clearLastInstallError()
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
    appendLog("Runtime reset complete. State=${_state.value::class.java.simpleName}")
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
    val bis = BufferedInputStream(file.inputStream(), 64 * 1024)
    val name = file.name.lowercase(Locale.US)
    return when {
      name.endsWith(".tar.xz") || name.endsWith(".txz") -> {
        appendLog("Opening XZCompressorInputStream for ${file.name}")
        XZCompressorInputStream(bis)
      }
      name.endsWith(".tar.gz") || name.endsWith(".tgz") -> {
        appendLog("Opening GzipCompressorInputStream for ${file.name}")
        GzipCompressorInputStream(bis)
      }
      else -> {
        appendLog("Opening raw TAR stream for ${file.name}")
        bis
      }
    }
  }

  companion object {
    private const val MAX_MEMORY_LOG_LINES = 250
    private const val MAX_LOG_FILE_BYTES = 1024L * 1024L

    private fun stripArchiveExtensions(name: String): String = name
      .removeSuffix(".tar.xz")
      .removeSuffix(".txz")
      .removeSuffix(".tar.gz")
      .removeSuffix(".tgz")
      .removeSuffix(".tar")

    private fun formatThrowable(t: Throwable): String {
      val topStack = t.stackTrace.take(8).joinToString("\n  at ")
      return "${t::class.java.name}: ${t.message ?: "(no message)"}\n  at $topStack"
    }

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
     * Uses lexical path normalization so Debian merged-/usr absolute symlinks (e.g. bin -> /usr/bin)
     * never falsely resolve against the Android host filesystem.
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
      val rootPath = targetRoot.toPath().toAbsolutePath().normalize()
      val targetPath = if (cleaned.isEmpty()) rootPath else rootPath.resolve(cleaned).normalize()
      if (targetPath != rootPath && !targetPath.startsWith(rootPath)) {
        throw SecurityException("Entry escapes target root: $entryName")
      }
      return targetPath.toFile()
    }

    /**
     * Validates that a symlink target stays within targetRoot (or relative without escaping root) (T02).
     * Uses lexical path normalization to avoid host-filesystem symlink resolution false positives.
     */
    fun validateSymlinkTarget(targetRoot: File, linkFile: File, linkTarget: String) {
      if (linkTarget.contains("\u0000")) throw SecurityException("Null in symlink target")
      if (linkTarget.startsWith("/")) {
        // Inside a rootfs, absolute symlinks like /usr/bin/python3 -> python3.13 or /bin -> /usr/bin
        // are valid as long as they do not contain parent traversal segments.
        if (linkTarget.split('/').any { it == ".." }) {
          throw SecurityException("Symlink traversal rejected: $linkTarget")
        }
        return
      }
      val rootPath = targetRoot.toPath().toAbsolutePath().normalize()
      val parentPath = (linkFile.parentFile?.toPath() ?: rootPath).toAbsolutePath().normalize()
      val resolvedPath = parentPath.resolve(linkTarget).normalize()
      if (resolvedPath != rootPath && !resolvedPath.startsWith(rootPath)) {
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

          val rawName = when {
            entry.name.startsWith("./") -> entry.name.removePrefix("./")
            entry.name.startsWith("/") -> entry.name.trimStart('/')
            else -> entry.name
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
              if (outFile.exists() || isSymlink(outFile)) outFile.delete()
              createSymlinkSafe(entry.linkName, outFile)
            }
            entry.isLink -> {
              val linkSrc = resolveSafeTarTarget(targetRoot, entry.linkName.removePrefix("./"))
              outFile.parentFile?.mkdirs()
              if (outFile.exists() || isSymlink(outFile)) outFile.delete()
              if (linkSrc.exists() && linkSrc.isFile) {
                linkSrc.copyTo(outFile, overwrite = true)
                applyModeQuiet(outFile, entry.mode)
              } else {
                createSymlinkSafe(linkSrc.relativeTo(outFile.parentFile ?: targetRoot).path, outFile)
              }
            }
            else -> {
              outFile.parentFile?.mkdirs()
              if (isSymlink(outFile)) outFile.delete()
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

    private fun isSymlink(file: File): Boolean = runCatching {
      java.nio.file.Files.isSymbolicLink(file.toPath())
    }.getOrDefault(false)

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
