package com.example.runtime

import android.content.Context
import android.os.Build
import java.io.File

/**
 * 2 MB thread-safe ring buffer preserving recent terminal output bytes so sessions
 * can re-attach seamlessly after page switches or configuration changes (Section 3, T07).
 */
class ByteRingBuffer(val capacity: Int = 2 * 1024 * 1024) {
  private val buffer = ByteArray(capacity)
  private var writePos = 0
  private var totalWritten = 0L

  @Synchronized
  fun append(data: ByteArray, offset: Int = 0, length: Int = data.size) {
    if (length <= 0) return
    var srcOff = offset
    var remaining = length
    if (remaining >= capacity) {
      srcOff += (remaining - capacity)
      remaining = capacity
      totalWritten += (length - capacity)
    }
    val firstCopy = minOf(remaining, capacity - writePos)
    System.arraycopy(data, srcOff, buffer, writePos, firstCopy)
    val secondCopy = remaining - firstCopy
    if (secondCopy > 0) {
      System.arraycopy(data, srcOff + firstCopy, buffer, 0, secondCopy)
    }
    writePos = (writePos + remaining) % capacity
    totalWritten += remaining
  }

  @Synchronized
  fun snapshot(): ByteArray {
    val size = minOf(totalWritten, capacity.toLong()).toInt()
    val out = ByteArray(size)
    if (totalWritten <= capacity) {
      System.arraycopy(buffer, 0, out, 0, size)
    } else {
      val tailLen = capacity - writePos
      System.arraycopy(buffer, writePos, out, 0, tailLen)
      System.arraycopy(buffer, 0, out, tailLen, writePos)
    }
    return out
  }

  @Synchronized
  fun snapshotUtf8(): String = String(snapshot(), Charsets.UTF_8)

  @Synchronized
  fun clear() {
    writePos = 0
    totalWritten = 0L
  }

  @Synchronized
  fun size(): Int = minOf(totalWritten, capacity.toLong()).toInt()
}

/**
 * Coalesces PTY output into <= 64 KB chunks with credit-based flow control that pauses
 * the reader thread when > 1 MB is un-acknowledged by the UI (Section 3, T06).
 */
class PtyFlowController(
  val maxUnackedBytes: Long = 1024L * 1024L,
  val maxChunkBytes: Int = 64 * 1024,
) {
  private val lock = Object()
  private var nextSeq = 1L
  private var unackedBytes = 0L
  private val seqSizes = LinkedHashMap<Long, Int>()
  @Volatile private var closed = false

  fun nextChunk(bytes: ByteArray): Pair<Long, ByteArray> {
    synchronized(lock) {
      while (!closed && unackedBytes >= maxUnackedBytes) {
        lock.wait(25L)
      }
      val seq = nextSeq++
      seqSizes[seq] = bytes.size
      unackedBytes += bytes.size
      return seq to bytes
    }
  }

  fun ack(seq: Long) {
    synchronized(lock) {
      val it = seqSizes.entries.iterator()
      while (it.hasNext()) {
        val entry = it.next()
        if (entry.key <= seq) {
          unackedBytes = (unackedBytes - entry.value).coerceAtLeast(0L)
          it.remove()
        } else {
          break
        }
      }
      lock.notifyAll()
    }
  }

  fun unacked(): Long = synchronized(lock) { unackedBytes }

  fun close() {
    synchronized(lock) {
      closed = true
      lock.notifyAll()
    }
  }
}

/**
 * Diagnostic health report for TitanCode Runtime Doctor (Section 4.3, 4.7, 9.3, R14, T31, T32).
 */
data class PhantomProcessGuide(
  val sdkInt: Int,
  val androidLabel: String,
  val summary: String,
  val steps: List<String>,
  val adbCommand: String? = null,
  val verifyCommand: String? = null,
)

data class DoctorReport(
  val appVersion: String,
  val deviceAbi: String,
  val supported64Bit: Boolean,
  val pageSizeBytes: Long,
  val androidSdk: Int,
  val freeSpaceMb: Long,
  val prootBundled: Boolean,
  val ptyLibLoaded: Boolean,
  val rootfsInstalled: Boolean,
  val rootfsVersion: String?,
  val dnsServers: List<String>,
  val dnsWarning: String?,
  val noSeccompMode: Boolean,
  val pwshAvailable: Boolean,
  val lastProotError: String?,
  val phantomGuide: PhantomProcessGuide,
  val checks: List<SelfTestCheck>,
  val bundledRootfsInfo: String = "none",
  val lastInstallError: String? = null,
  val installLogPath: String? = null,
) {
  /**
   * Generates a shareable plain-text diagnostics report, guaranteeing no env secret values leak (T31, T34).
   */
  fun toRedactedText(envKeysOnly: List<String> = emptyList()): String = buildString {
    appendLine("TitanCode v$appVersion — Runtime Doctor Report")
    appendLine("==============================================")
    appendLine("Device ABI: $deviceAbi (arm64/64-bit: $supported64Bit)")
    appendLine("Android SDK: $androidSdk | Page size: ${pageSizeBytes / 1024} KB")
    appendLine("Free space: ${freeSpaceMb} MB")
    appendLine("libtitanpty.so loaded: $ptyLibLoaded | libproot.so bundled: $prootBundled")
    appendLine("Bundled rootfs asset: $bundledRootfsInfo")
    appendLine("Rootfs installed: $rootfsInstalled (version: ${rootfsVersion ?: "none"})")
    appendLine("Seccomp disabled (PROOT_NO_SECCOMP=1): $noSeccompMode")
    appendLine("PowerShell 7 available: $pwshAvailable")
    appendLine("DNS servers: ${if (dnsServers.isEmpty()) "NONE (${dnsWarning ?: "check network"})" else dnsServers.joinToString(", ")}")
    if (!lastInstallError.isNullOrBlank()) {
      appendLine("Last install error: $lastInstallError")
    }
    if (!installLogPath.isNullOrBlank()) {
      appendLine("Install log file: $installLogPath")
    }
    if (!lastProotError.isNullOrBlank()) {
      appendLine("Last proot error: $lastProotError")
    }
    if (envKeysOnly.isNotEmpty()) {
      appendLine("Configured env var keys (values redacted): ${envKeysOnly.joinToString(", ")}")
    }
    appendLine()
    appendLine("Checks:")
    checks.forEach { c ->
      val mark = if (c.passed) "PASS" else "FAIL"
      appendLine("[$mark] ${c.label}: ${c.output}")
      if (!c.passed && !c.advice.isNullOrBlank()) {
        appendLine("       Fix: ${c.advice}")
      }
    }
    appendLine()
    appendLine("Background keep-alive (${phantomGuide.androidLabel}):")
    phantomGuide.steps.forEachIndexed { idx, s -> appendLine("  ${idx + 1}. $s") }
    phantomGuide.adbCommand?.let { appendLine("  ADB: $it") }
  }
}

object RuntimeDoctor {

  fun phantomProcessGuideForSdk(sdkInt: Int): PhantomProcessGuide = when {
    sdkInt >= 34 -> PhantomProcessGuide(
      sdkInt = sdkInt,
      androidLabel = "Android 14+ (API $sdkInt)",
      summary = "Android limits apps to 32 child processes unless disabled in Developer options.",
      steps = listOf(
        "Open Settings → About phone and tap Build number 7 times to enable Developer options.",
        "Open Settings → System → Developer options.",
        "Enable 'Disable child process restrictions'.",
        "Set Battery usage for TitanCode to 'Unrestricted'.",
      ),
      adbCommand = "adb shell settings put global settings_enable_monitor_phantom_procs false",
      verifyCommand = "adb shell settings get global settings_enable_monitor_phantom_procs",
    )
    sdkInt in 31..33 -> PhantomProcessGuide(
      sdkInt = sdkInt,
      androidLabel = "Android 12–13 (API $sdkInt)",
      summary = "Android 12–13 kills heavy child processes (signal 9 / exit 137) via the phantom process killer.",
      steps = listOf(
        "Enable Developer options → Wireless debugging on your phone.",
        "Pair via ADB (from a computer or another tool on the same Wi-Fi).",
        "Run the ADB command below to disable phantom process monitoring.",
        "Verify with the check command — it must print 'false'.",
      ),
      adbCommand = "adb shell settings put global settings_enable_monitor_phantom_procs false",
      verifyCommand = "adb shell settings get global settings_enable_monitor_phantom_procs",
    )
    else -> PhantomProcessGuide(
      sdkInt = sdkInt,
      androidLabel = "Android ${sdkInt} (pre-12)",
      summary = "Phantom process killer is not active on this Android version; battery optimization can still kill background terminals.",
      steps = listOf(
        "Open Settings → Apps → TitanCode → Battery.",
        "Choose 'Unrestricted' / 'Don't optimize'.",
      ),
    )
  }

  fun detectPageSizeBytes(): Long = runCatching {
    android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE)
  }.getOrDefault(4096L)

  fun buildReport(
    context: Context,
    appVersion: String,
    installer: RuntimeInstaller,
  ): DoctorReport {
    val sdk = Build.VERSION.SDK_INT
    val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
    val supported64 = abis.any { it == "arm64-v8a" || it == "x86_64" }
    val primaryAbi = abis.firstOrNull() ?: "unknown"
    val freeMb = installer.freeSpaceBytes() / (1024L * 1024L)
    val meta = installer.readMetadata()
    val prootBundled = installer.prootBinaryFile().exists() && installer.loaderBinaryFile().exists()
    val ptyLoaded = TitanPtyNative.isNativeAvailable
    val rootfsOk = meta != null && installer.debianDir.exists() && File(installer.debianDir, "bin").exists()
    val bundledInfo = installer.bundledAssetSummary()
    val lastInstallErr = installer.readLastInstallError()
    val installLogPath = installer.installLogFile.absolutePath
    val dns = SystemFilesGenerator.readAndroidDnsServers(context)
    val resolvCheck = SystemFilesGenerator.buildResolvConf(dns)
    val pageSize = detectPageSizeBytes()

    val rootfsOutput = when {
      rootfsOk -> "Installed (v${meta?.rootfsVersion})"
      !lastInstallErr.isNullOrBlank() -> "Install failed: ${lastInstallErr.lineSequence().firstOrNull().orEmpty()}"
      bundledInfo != "none" -> "Not installed — bundled asset found: $bundledInfo"
      else -> "Not installed (no archive found in assets/rootfs/)"
    }
    val rootfsAdvice = when {
      rootfsOk -> null
      !lastInstallErr.isNullOrBlank() -> "Review the install log below, tap 'Copy log' to share, or tap 'Install runtime now' to retry."
      bundledInfo != "none" -> "Tap 'Install runtime now' below to extract the bundled Debian 13 rootfs."
      else -> "Build with .github/workflows/build.yml or scripts/build-rootfs.sh."
    }

    val checks = listOf(
      SelfTestCheck(
        id = "abi",
        label = "64-bit CPU ABI",
        passed = supported64,
        output = abis.joinToString(", ").ifBlank { "unknown" },
        advice = if (!supported64) "32-bit-only phones are unsupported for Debian arm64 rootfs." else null,
      ),
      SelfTestCheck(
        id = "pty",
        label = "Native PTY library (libtitanpty.so)",
        passed = ptyLoaded,
        output = if (ptyLoaded) "Loaded" else "Not bundled in this build",
        advice = if (!ptyLoaded) "Compile native libraries with scripts/build-native.sh and rebuild via scripts/build-apk.sh --artifacts <dir>." else null,
      ),
      SelfTestCheck(
        id = "proot",
        label = "proot binaries (libproot.so + loader)",
        passed = prootBundled,
        output = if (prootBundled) "Found in nativeLibraryDir" else "Not bundled in this build",
        advice = if (!prootBundled) "Run scripts/build-native.sh or use CI workflow artifacts." else null,
      ),
      SelfTestCheck(
        id = "rootfs",
        label = "Debian 13 rootfs",
        passed = rootfsOk,
        output = rootfsOutput,
        advice = rootfsAdvice,
      ),
      SelfTestCheck(
        id = "dns",
        label = "System DNS resolver",
        passed = !resolvCheck.hasWarning,
        output = if (dns.isEmpty()) "None reported" else dns.joinToString(", "),
        advice = resolvCheck.warningMessage,
      ),
      SelfTestCheck(
        id = "space",
        label = "Free storage",
        passed = freeMb >= 512L,
        output = "${freeMb} MB free",
        advice = if (freeMb < 512L) "Free at least 512 MB (1+ GB recommended for Node/Python packages)." else null,
      ),
      SelfTestCheck(
        id = "pagesize",
        label = "Kernel page size",
        passed = true,
        output = "${pageSize / 1024} KB (16 KB ELF alignment enabled in CMake/CI)",
      ),
    )

    return DoctorReport(
      appVersion = appVersion,
      deviceAbi = primaryAbi,
      supported64Bit = supported64,
      pageSizeBytes = pageSize,
      androidSdk = sdk,
      freeSpaceMb = freeMb,
      prootBundled = prootBundled,
      ptyLibLoaded = ptyLoaded,
      rootfsInstalled = rootfsOk,
      rootfsVersion = meta?.rootfsVersion,
      dnsServers = dns,
      dnsWarning = resolvCheck.warningMessage,
      noSeccompMode = meta?.noSeccomp ?: false,
      pwshAvailable = meta?.pwshAvailable ?: false,
      lastProotError = meta?.lastProotError,
      phantomGuide = phantomProcessGuideForSdk(sdk),
      checks = checks,
      bundledRootfsInfo = bundledInfo,
      lastInstallError = lastInstallErr,
      installLogPath = installLogPath,
    )
  }
}
