package com.example.runtime

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class SessionStatus(val label: String) {
  STARTING("Starting"),
  RUNNING("Running"),
  FAILSAFE("Limited mode"),
  EXITED("Exited"),
  KILLED("Killed by Android"),
}

data class PtyOutputChunk(
  val sessionId: String,
  val seq: Long,
  val data: ByteArray,
  val text: String,
)

data class ManagedPtySession(
  val id: String,
  var title: String,
  val profile: GuestShellProfile,
  val projectId: String,
  val projectName: String,
  val projectHostDir: String,
  val overlayBaseDir: String? = null,
  val ringBuffer: ByteRingBuffer = ByteRingBuffer(2 * 1024 * 1024),
  val flowController: PtyFlowController = PtyFlowController(),
  val isRunSession: Boolean = false,
) {
  val statusFlow = MutableStateFlow(SessionStatus.STARTING)
  val cwdFlow = MutableStateFlow("/workspace/${ProotCommandBuilder.sanitizeGuestProjectSegment(projectName)}")
  val lastExitCodeFlow = MutableStateFlow<Int?>(null)
  val failsafeReasonFlow = MutableStateFlow<String?>(null)
  val pwshFallbackNoticeFlow = MutableStateFlow<String?>(null)

  @Volatile internal var process: PtyProcess? = null
  @Volatile internal var readerJob: Job? = null
  @Volatile internal var startedAtMs: Long = 0L
  @Volatile internal var seccompRetried: Boolean = false

  fun writeText(text: String) {
    process?.write(text.toByteArray(Charsets.UTF_8))
  }

  fun writeBytes(bytes: ByteArray) {
    process?.write(bytes)
  }

  fun resize(cols: Int, rows: Int) {
    process?.resize(cols, rows)
  }

  fun ack(seq: Long) {
    flowController.ack(seq)
  }
}

/**
 * Owns up to maxSessions concurrent PTY sessions backed by proot + libtitanpty.so,
 * with 16 ms / 64 KB coalescing, 1 MB unacked flow control, 2 MB ring buffers,
 * automatic PROOT_NO_SECCOMP=1 retry, and failsafe /system/bin/sh fallback when proot is unavailable.
 */
class SessionManager(
  private val context: Context?,
  val installer: RuntimeInstaller,
  private val launcher: PtyLauncher = TitanPtyNative,
  val maxSessions: Int = 12,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val _sessions = MutableStateFlow<List<ManagedPtySession>>(emptyList())
  val sessions: StateFlow<List<ManagedPtySession>> = _sessions.asStateFlow()

  private val _outputEvents = MutableSharedFlow<PtyOutputChunk>(extraBufferCapacity = 512)
  val outputEvents: SharedFlow<PtyOutputChunk> = _outputEvents.asSharedFlow()

  @Volatile private var currentCols = 80
  @Volatile private var currentRows = 24
  @Volatile private var keepAwake = true
  @Volatile private var showRealLinuxPath = false

  fun configure(keepAwake: Boolean, showRealLinuxPath: Boolean) {
    this.keepAwake = keepAwake
    this.showRealLinuxPath = showRealLinuxPath
  }

  fun createSession(
    profile: GuestShellProfile,
    projectId: String,
    projectName: String,
    projectHostDir: String,
    overlayBaseDir: String? = null,
    title: String? = null,
    isRunSession: Boolean = false,
    userEnvVars: Map<String, String> = emptyMap(),
    initialCommand: String? = null,
  ): ManagedPtySession {
    val current = _sessions.value
    if (current.size >= maxSessions) {
      val oldestExited = current.firstOrNull { it.statusFlow.value == SessionStatus.EXITED || it.statusFlow.value == SessionStatus.KILLED }
      if (oldestExited != null) killSession(oldestExited.id)
      else throw IllegalStateException("Maximum of $maxSessions concurrent terminal sessions reached.")
    }

    val id = "term_" + UUID.randomUUID().toString().take(8)
    val defaultTitle = title ?: when {
      isRunSession -> "Run"
      profile == GuestShellProfile.POWERSHELL -> "pwsh ${current.count { it.profile == GuestShellProfile.POWERSHELL } + 1}"
      profile == GuestShellProfile.BASH -> "bash ${current.count { it.profile == GuestShellProfile.BASH } + 1}"
      profile == GuestShellProfile.PYTHON_REPL -> "python"
      else -> "node"
    }

    val session = ManagedPtySession(
      id = id,
      title = defaultTitle,
      profile = profile,
      projectId = projectId,
      projectName = projectName,
      projectHostDir = projectHostDir,
      overlayBaseDir = overlayBaseDir,
      isRunSession = isRunSession,
    )

    _sessions.update { it + session }
    syncService()
    spawnIntoSession(session, userEnvVars, initialCommand, forceNoSeccomp = false)
    return session
  }

  fun getOrCreateRunSession(
    profile: GuestShellProfile,
    projectId: String,
    projectName: String,
    projectHostDir: String,
    overlayBaseDir: String? = null,
    userEnvVars: Map<String, String> = emptyMap(),
  ): ManagedPtySession {
    val existing = _sessions.value.firstOrNull { it.isRunSession && it.projectId == projectId }
    if (existing != null && existing.statusFlow.value != SessionStatus.EXITED && existing.statusFlow.value != SessionStatus.KILLED) {
      return existing
    }
    if (existing != null) killSession(existing.id)
    return createSession(
      profile = profile,
      projectId = projectId,
      projectName = projectName,
      projectHostDir = projectHostDir,
      overlayBaseDir = overlayBaseDir,
      title = "Run",
      isRunSession = true,
      userEnvVars = userEnvVars,
    )
  }

  private fun spawnIntoSession(
    session: ManagedPtySession,
    userEnvVars: Map<String, String>,
    initialCommand: String?,
    forceNoSeccomp: Boolean,
  ) {
    session.readerJob?.cancel()
    session.process?.close()
    session.statusFlow.value = SessionStatus.STARTING
    session.startedAtMs = System.currentTimeMillis()

    val meta = installer.readMetadata()
    val useNoSeccomp = forceNoSeccomp || (meta?.noSeccomp == true)
    val rootfsReady = installer.debianDir.exists() && File(installer.debianDir, "bin").exists()
    val canRunProot = launcher.isNativeAvailable &&
      (launcher !== TitanPtyNative || (installer.hasNativeBinaries() && rootfsReady))

    session.readerJob = scope.launch {
      if (!canRunProot) {
        startFailsafeShell(session, userEnvVars, initialCommand)
        return@launch
      }

      try {
        if (context != null) {
          val resolv = SystemFilesGenerator.generateAll(context, installer.debianDir)
          if (resolv.hasWarning) {
            emitSystemText(session, "\u001b[33m[DNS warning] ${resolv.warningMessage}\u001b[0m\r\n")
          }
        }
        val tmpDir = context?.let { File(it.cacheDir, "proot-tmp") }
          ?: File(session.projectHostDir, ".titan_tmp")
        val fallbackPwsh = session.profile == GuestShellProfile.POWERSHELL && meta?.pwshAvailable == false
        if (fallbackPwsh) {
          val notice = "PowerShell 7 self-test failed on this device; started bash with PowerShell theme. Open Doctor for details."
          session.pwshFallbackNoticeFlow.value = notice
          emitSystemText(session, "\u001b[33m[$notice]\u001b[0m\r\n")
        }

        val spec = ProotLaunchSpec(
          prootBinary = installer.prootBinaryFile().absolutePath,
          loaderBinary = installer.loaderBinaryFile().absolutePath,
          rootfsDir = installer.debianDir.absolutePath,
          tmpDir = tmpDir.absolutePath,
          projectHostDir = session.projectHostDir,
          projectGuestName = session.projectName,
          profile = session.profile,
          overlayBaseDir = session.overlayBaseDir,
          noSeccomp = useNoSeccomp,
          showRealLinuxPath = showRealLinuxPath,
          userEnvVars = userEnvVars,
          fallbackBashForPwsh = fallbackPwsh,
        )
        ProotCommandBuilder.ensureHostBindDirs(spec)
        val cmd = ProotCommandBuilder.build(spec)
        val proc = launcher.spawn(cmd.argv, cmd.env, spec.projectHostDir, currentCols, currentRows)
        session.process = proc
        session.statusFlow.value = SessionStatus.RUNNING

        if (!initialCommand.isNullOrBlank()) {
          session.writeText(initialCommand.trimEnd('\r', '\n') + "\r")
        }

        pumpOutput(session, proc, allowSeccompRetry = !useNoSeccomp && !session.seccompRetried, userEnvVars)
      } catch (e: Exception) {
        val prevMeta = installer.readMetadata()
        if (prevMeta != null) {
          installer.saveMetadata(prevMeta.copy(lastProotError = e.message))
        }
        if (!useNoSeccomp && !session.seccompRetried) {
          session.seccompRetried = true
          emitSystemText(session, "\u001b[33m[proot] Retrying with PROOT_NO_SECCOMP=1…\u001b[0m\r\n")
          spawnIntoSession(session, userEnvVars, initialCommand, forceNoSeccomp = true)
        } else {
          startFailsafeShell(session, userEnvVars, initialCommand, reason = e.message ?: "proot failed to start")
        }
      }
    }
  }

  private fun startFailsafeShell(
    session: ManagedPtySession,
    userEnvVars: Map<String, String>,
    initialCommand: String?,
    reason: String? = null,
  ) {
    val why = reason ?: buildString {
      if (!installer.hasNativeBinaries()) append("Native proot/PTY binaries are not bundled in this build (compile via scripts/build-native.sh). ")
      if (!File(installer.debianDir, "bin").exists()) append("Debian 13 arm64 rootfs is not installed yet (build via scripts/build-rootfs.sh).")
    }.trim()
    session.failsafeReasonFlow.value = why
    session.statusFlow.value = SessionStatus.FAILSAFE
    emitSystemText(
      session,
      "\u001b[1;31m[Limited mode — Linux runtime unavailable]\u001b[0m\r\n" +
        "\u001b[33m$why\u001b[0m\r\n" +
        "\u001b[90mOpened Android /system/bin/sh failsafe. Tap Doctor for exact fix steps.\u001b[0m\r\n",
    )

    try {
      val pb = ProcessBuilder("/system/bin/sh")
        .directory(File(session.projectHostDir).takeIf { it.exists() })
        .redirectErrorStream(true)
      pb.environment()["TERM"] = "xterm-256color"
      pb.environment()["HOME"] = session.projectHostDir
      userEnvVars.forEach { (k, v) -> if (k != "LD_PRELOAD") pb.environment()[k] = v }
      val proc = PipeFallbackProcess(pb.start())
      session.process = proc
      if (!initialCommand.isNullOrBlank()) {
        session.writeText(initialCommand.trimEnd('\r', '\n') + "\n")
      }
      pumpOutput(session, proc, allowSeccompRetry = false, userEnvVars = userEnvVars)
    } catch (e: Exception) {
      session.statusFlow.value = SessionStatus.EXITED
      session.lastExitCodeFlow.value = 127
      emitSystemText(session, "\u001b[31m[Failsafe shell failed: ${e.message}]\u001b[0m\r\n")
    }
  }

  private fun pumpOutput(
    session: ManagedPtySession,
    proc: PtyProcess,
    allowSeccompRetry: Boolean,
    userEnvVars: Map<String, String>,
  ) {
    val rawBuf = ByteArray(16 * 1024)
    val coalesced = java.io.ByteArrayOutputStream(64 * 1024)
    var lastFlushMs = System.currentTimeMillis()
    val maxChunk = session.flowController.maxChunkBytes

    fun flushCoalesced() {
      if (coalesced.size() == 0) return
      val bytes = coalesced.toByteArray()
      coalesced.reset()
      lastFlushMs = System.currentTimeMillis()
      val (seq, chunk) = session.flowController.nextChunk(bytes)
      session.ringBuffer.append(chunk)
      val text = String(chunk, Charsets.UTF_8)
      parseOscMarkers(session, text)
      _outputEvents.tryEmit(PtyOutputChunk(session.id, seq, chunk, text))
    }

    while (true) {
      val n = proc.read(rawBuf)
      if (n == -2) {
        // idle timeout tick from FakePty — flush any buffered data
        flushCoalesced()
        continue
      }
      if (n <= 0) break
      coalesced.write(rawBuf, 0, n)
      val now = System.currentTimeMillis()
      if (coalesced.size() >= maxChunk || (now - lastFlushMs) >= 16L) {
        flushCoalesced()
      }
    }
    flushCoalesced()

    val exitCode = proc.waitForExit(noHang = false)
    session.lastExitCodeFlow.value = exitCode
    val livedMs = System.currentTimeMillis() - session.startedAtMs

    // Self-heal: if proot died within 2s, retry once with PROOT_NO_SECCOMP=1 and persist working mode (Section 4.6).
    if (allowSeccompRetry && exitCode != 0 && livedMs < 2000L && !session.seccompRetried) {
      session.seccompRetried = true
      emitSystemText(session, "\r\n\u001b[33m[proot] Exited early (code $exitCode). Retrying with PROOT_NO_SECCOMP=1…\u001b[0m\r\n")
      installer.readMetadata()?.let { installer.saveMetadata(it.copy(noSeccomp = true)) }
      spawnIntoSession(session, userEnvVars, null, forceNoSeccomp = true)
      return
    }

    if (exitCode == 137) {
      session.statusFlow.value = SessionStatus.KILLED
      emitSystemText(
        session,
        "\r\n\u001b[1;31m[Session ended — killed by Android (signal 9 / exit 137). Open Runtime → Keep terminal alive for the fix.]\u001b[0m\r\n",
      )
    } else if (session.statusFlow.value != SessionStatus.FAILSAFE) {
      session.statusFlow.value = SessionStatus.EXITED
      emitSystemText(session, "\r\n\u001b[90m[Process exited with code $exitCode]\u001b[0m\r\n")
    }
    syncService()
  }

  private fun parseOscMarkers(session: ManagedPtySession, chunk: String) {
    // OSC 133;D;<exitCode>
    val exitMatch = Regex("\u001b\\]133;D;(-?\\d+)(?:\u0007|\u001b\\\\)").findAll(chunk).lastOrNull()
    exitMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { session.lastExitCodeFlow.value = it }

    // OSC 7;file://localhost<cwd>
    val cwdMatch = Regex("\u001b\\]7;file://[^/]*(/[^\u0007\u001b]+)(?:\u0007|\u001b\\\\)").findAll(chunk).lastOrNull()
    cwdMatch?.groupValues?.getOrNull(1)?.let { session.cwdFlow.value = it }
  }

  private fun emitSystemText(session: ManagedPtySession, text: String) {
    val bytes = text.toByteArray(Charsets.UTF_8)
    session.ringBuffer.append(bytes)
    _outputEvents.tryEmit(PtyOutputChunk(session.id, 0L, bytes, text))
  }

  fun renameSession(sessionId: String, newTitle: String) {
    val clean = newTitle.trim().take(24)
    if (clean.isEmpty()) return
    _sessions.update { list ->
      list.map { if (it.id == sessionId) { it.title = clean; it } else it }
    }
  }

  fun duplicateSession(sessionId: String, userEnvVars: Map<String, String> = emptyMap()): ManagedPtySession? {
    val src = _sessions.value.firstOrNull { it.id == sessionId } ?: return null
    return createSession(
      profile = src.profile,
      projectId = src.projectId,
      projectName = src.projectName,
      projectHostDir = src.projectHostDir,
      overlayBaseDir = src.overlayBaseDir,
      title = "${src.title} (2)",
      userEnvVars = userEnvVars,
    )
  }

  fun restartSession(sessionId: String, userEnvVars: Map<String, String> = emptyMap()) {
    val session = _sessions.value.firstOrNull { it.id == sessionId } ?: return
    session.ringBuffer.clear()
    session.lastExitCodeFlow.value = null
    spawnIntoSession(session, userEnvVars, initialCommand = null, forceNoSeccomp = false)
  }

  fun killSession(sessionId: String) {
    val session = _sessions.value.firstOrNull { it.id == sessionId } ?: return
    session.flowController.close()
    session.readerJob?.cancel()
    session.process?.kill(PtyProcess.SIGTERM)
    session.process?.close()
    _sessions.update { list -> list.filterNot { it.id == sessionId } }
    syncService()
  }

  fun killAll() {
    _sessions.value.toList().forEach { killSession(it.id) }
  }

  fun resizeAll(cols: Int, rows: Int) {
    currentCols = cols.coerceIn(20, 400)
    currentRows = rows.coerceIn(5, 200)
    _sessions.value.forEach { it.resize(currentCols, currentRows) }
  }

  private fun syncService() {
    val ctx = context ?: return
    val alive = _sessions.value.count {
      it.statusFlow.value == SessionStatus.RUNNING ||
        it.statusFlow.value == SessionStatus.STARTING ||
        it.statusFlow.value == SessionStatus.FAILSAFE
    }
    TerminalService.sync(ctx, alive, keepAwake)
  }

  fun dispose() {
    killAll()
    scope.cancel()
  }
}
