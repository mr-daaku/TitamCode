package com.example.terminal

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class TerminalConnectionState(val label: String) {
  CONNECTING("Connecting"),
  RECONNECTING("Reconnecting"),
  CONNECTED("Connected"),
  DISCONNECTED("Disconnected"),
  ERROR("Failed"),
}

data class NodeInterceptRequest(
  val filePath: String,
  val args: List<String>,
)

interface TerminalBackend {
  val backendLabel: String
  val status: StateFlow<TerminalConnectionState>
  val outputFlow: SharedFlow<String>
  fun connect(cols: Int, rows: Int)
  fun write(data: String)
  fun resize(cols: Int, rows: Int)
  fun disconnect()
}

class PtyWebSocketBackend(
  private val wsUrl: String,
  private val token: String,
) : TerminalBackend {

  override val backendLabel: String = "Remote PTY"

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val client = OkHttpClient.Builder()
    .readTimeout(0, TimeUnit.MILLISECONDS)
    .pingInterval(20, TimeUnit.SECONDS)
    .build()

  private var webSocket: WebSocket? = null
  private var reconnectJob: Job? = null
  private var manualDisconnect = false
  private var reconnectAttempt = 0
  private var lastCols = 80
  private var lastRows = 24

  private val _status = MutableStateFlow(TerminalConnectionState.DISCONNECTED)
  override val status: StateFlow<TerminalConnectionState> = _status.asStateFlow()

  private val _outputFlow = MutableSharedFlow<String>(extraBufferCapacity = 256)
  override val outputFlow: SharedFlow<String> = _outputFlow.asSharedFlow()

  override fun connect(cols: Int, rows: Int) {
    lastCols = cols
    lastRows = rows
    manualDisconnect = false
    reconnectJob?.cancel()
    reconnectAttempt = 0
    openSocket(isRetry = false)
  }

  private fun openSocket(isRetry: Boolean) {
    webSocket?.cancel()
    webSocket = null
    _status.value = if (isRetry) TerminalConnectionState.RECONNECTING else TerminalConnectionState.CONNECTING
    val cleanUrl = wsUrl.trim()
    if (cleanUrl.isEmpty()) {
      _status.value = TerminalConnectionState.ERROR
      _outputFlow.tryEmit("\r\n\u001b[31m[TitanCode] Terminal WebSocket URL is empty. Configure it in Settings.\u001b[0m\r\n")
      return
    }

    val separator = if (cleanUrl.contains("?")) "&" else "?"
    val encodedToken = runCatching { URLEncoder.encode(token, "UTF-8") }.getOrDefault(token)
    val finalUrl = "${cleanUrl}${separator}token=$encodedToken&cols=$lastCols&rows=$lastRows"

    if (!isRetry) {
      _outputFlow.tryEmit("\u001b[36m[TitanCode] Connecting to $cleanUrl...\u001b[0m\r\n")
    }

    val request = try {
      Request.Builder()
        .url(finalUrl)
        .header("Authorization", "Bearer $token")
        .build()
    } catch (e: Exception) {
      _status.value = TerminalConnectionState.ERROR
      _outputFlow.tryEmit("\u001b[31m[TitanCode] Invalid URL: ${e.message}\u001b[0m\r\n")
      return
    }

    webSocket = client.newWebSocket(
      request,
      object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
          reconnectAttempt = 0
          _status.value = TerminalConnectionState.CONNECTED
          _outputFlow.tryEmit("\u001b[32m[PTY Connected]\u001b[0m\r\n")
          resize(lastCols, lastRows)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
          val decoded = try {
            val obj = JSONObject(text)
            if (obj.has("data")) obj.getString("data") else text
          } catch (_: Exception) {
            text
          }
          _outputFlow.tryEmit(decoded)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
          if (!manualDisconnect) {
            scheduleReconnect("Closed ($code) $reason")
          } else {
            _status.value = TerminalConnectionState.DISCONNECTED
          }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
          if (!manualDisconnect) {
            scheduleReconnect(t.message ?: "unreachable")
          } else {
            _status.value = TerminalConnectionState.ERROR
          }
        }
      },
    )
  }

  private fun scheduleReconnect(reason: String) {
    if (manualDisconnect) return
    if (reconnectAttempt >= 3) {
      _status.value = TerminalConnectionState.ERROR
      _outputFlow.tryEmit(
        "\r\n\u001b[31m[PTY Connection Failed: $reason]\u001b[0m\r\n" +
          "\u001b[90mTip: Start server/ (npm start) or switch to Local Shell in Settings.\u001b[0m\r\n"
      )
      return
    }
    reconnectAttempt++
    val backoffMs = (1500L shl (reconnectAttempt - 1)).coerceAtMost(8000L)
    _status.value = TerminalConnectionState.RECONNECTING
    _outputFlow.tryEmit("\r\n\u001b[33m[Reconnecting in ${backoffMs / 1000}s (attempt $reconnectAttempt/3)...]\u001b[0m\r\n")
    reconnectJob?.cancel()
    reconnectJob = scope.launch {
      delay(backoffMs)
      if (!manualDisconnect) {
        openSocket(isRetry = true)
      }
    }
  }

  override fun write(data: String) {
    val payload = JSONObject().put("type", "input").put("data", data).toString()
    webSocket?.send(payload)
  }

  override fun resize(cols: Int, rows: Int) {
    lastCols = cols
    lastRows = rows
    val payload = JSONObject().put("type", "resize").put("cols", cols).put("rows", rows).toString()
    webSocket?.send(payload)
  }

  override fun disconnect() {
    manualDisconnect = true
    reconnectJob?.cancel()
    reconnectJob = null
    webSocket?.close(1000, "Client closed")
    webSocket = null
    _status.value = TerminalConnectionState.DISCONNECTED
  }

  fun dispose() {
    disconnect()
    scope.cancel()
  }

  companion object {
    suspend fun testConnection(wsUrl: String, token: String): Pair<Boolean, String> {
      val cleanUrl = wsUrl.trim()
      if (cleanUrl.isEmpty()) return false to "URL is empty"
      val separator = if (cleanUrl.contains("?")) "&" else "?"
      val encodedToken = runCatching { URLEncoder.encode(token, "UTF-8") }.getOrDefault(token)
      val finalUrl = "${cleanUrl}${separator}token=$encodedToken&cols=80&rows=24"
      val request = runCatching {
        Request.Builder()
          .url(finalUrl)
          .header("Authorization", "Bearer $token")
          .build()
      }.getOrElse { return false to "Invalid URL: ${it.message}" }

      val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

      val start = System.currentTimeMillis()
      val deferred = CompletableDeferred<Pair<Boolean, String>>()
      val ws = client.newWebSocket(
        request,
        object : WebSocketListener() {
          override fun onOpen(webSocket: WebSocket, response: Response) {
            val latency = System.currentTimeMillis() - start
            webSocket.close(1000, "Test OK")
            deferred.complete(true to "Connected (${latency} ms)")
          }

          override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            deferred.complete(false to "Failed: ${t.message ?: "Unreachable"}")
          }
        },
      )
      return withTimeoutOrNull(5000L) { deferred.await() } ?: run {
        ws.cancel()
        false to "Timed out after 5s"
      }
    }
  }
}

class LocalShellBackend(
  private val workspaceDir: File,
  private val onInterceptNode: (NodeInterceptRequest) -> Unit = {},
  private val onInterceptStdin: ((String) -> Boolean)? = null,
) : TerminalBackend {

  override val backendLabel: String = "Local Shell (Experimental)"

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var process: Process? = null
  private var writer: BufferedWriter? = null
  private var readerJob: Job? = null
  private var currentDir: File = workspaceDir
  private var lastCols = 80
  private var lastRows = 24

  private val missingCmdRegex = Regex("([A-Za-z0-9_.-]+):\\s*(?:inaccessible or )?not found")
  private val trackedTools = setOf("node", "nodejs", "npm", "npx", "git", "python", "python3", "pip")

  private val _status = MutableStateFlow(TerminalConnectionState.DISCONNECTED)
  override val status: StateFlow<TerminalConnectionState> = _status.asStateFlow()

  private val _outputFlow = MutableSharedFlow<String>(extraBufferCapacity = 256)
  override val outputFlow: SharedFlow<String> = _outputFlow.asSharedFlow()

  private val _missingCommandFlow = MutableSharedFlow<String>(extraBufferCapacity = 16)
  val missingCommandFlow: SharedFlow<String> = _missingCommandFlow.asSharedFlow()

  private fun promptText(): String {
    val rel = runCatching { currentDir.relativeTo(workspaceDir).path.replace(File.separatorChar, '/') }.getOrDefault("")
    val display = if (rel.isBlank()) "~/workspace" else "~/workspace/$rel"
    return "\u001b[36m$display\u001b[0m $ "
  }

  override fun connect(cols: Int, rows: Int) {
    lastCols = cols
    lastRows = rows
    disconnect()
    currentDir = workspaceDir
    _status.value = TerminalConnectionState.CONNECTING
    readerJob = scope.launch {
      try {
        val pb = ProcessBuilder("/system/bin/sh")
          .directory(workspaceDir.takeIf { it.exists() })
          .redirectErrorStream(true)
        pb.environment()["TERM"] = "xterm-256color"
        pb.environment()["HOME"] = workspaceDir.absolutePath
        pb.environment()["PATH"] = "/system/bin:/system/xbin"
        pb.environment()["PWD"] = workspaceDir.absolutePath
        pb.environment()["COLUMNS"] = cols.toString()
        pb.environment()["LINES"] = rows.toString()

        val proc = pb.start()
        process = proc
        writer = BufferedWriter(OutputStreamWriter(proc.outputStream))
        _status.value = TerminalConnectionState.CONNECTED
        _outputFlow.tryEmit("\u001b[32m[Local Shell /system/bin/sh active]\u001b[0m\r\n${promptText()}")

        val stream = proc.inputStream
        val buf = ByteArray(4096)
        while (true) {
          val read = stream.read(buf)
          if (read <= 0) break
          val chunk = String(buf, 0, read, Charsets.UTF_8)
          _outputFlow.tryEmit(chunk)
          checkMissingCommand(chunk)
        }
        val code = proc.waitFor()
        _status.value = TerminalConnectionState.DISCONNECTED
        _outputFlow.tryEmit("\r\n\u001b[33m[Shell exited with code $code]\u001b[0m\r\n")
      } catch (e: Exception) {
        _status.value = TerminalConnectionState.ERROR
        _outputFlow.tryEmit("\r\n\u001b[31m[Local Shell Error: ${e.message}]\u001b[0m\r\n")
      }
    }
  }

  private fun checkMissingCommand(chunk: String) {
    val match = missingCmdRegex.find(chunk)
    val cmd = match?.groupValues?.getOrNull(1)?.lowercase()
    if (cmd != null && cmd in trackedTools) {
      _missingCommandFlow.tryEmit(cmd)
    } else if (chunk.contains("inaccessible or not found", ignoreCase = true) || chunk.contains("not found", ignoreCase = true)) {
      val hit = trackedTools.firstOrNull { chunk.contains(it, ignoreCase = true) }
      if (hit != null) _missingCommandFlow.tryEmit(hit)
    }
  }

  fun emitExternalOutput(ansiText: String) {
    _outputFlow.tryEmit(ansiText)
  }

  fun emitPrompt() {
    _outputFlow.tryEmit(promptText())
  }

  override fun write(data: String) {
    if (data == "\u0003") {
      // Ctrl+C: reset shell cleanly so stuck loops/commands stop immediately
      _outputFlow.tryEmit("^C\r\n")
      connect(lastCols, lastRows)
      return
    }

    val normalized = data.replace("\r", "\n")
    val trimmedCmd = normalized.trim()

    if (normalized.endsWith("\n") && onInterceptStdin?.invoke(trimmedCmd) == true) {
      _outputFlow.tryEmit("$trimmedCmd\r\n")
      return
    }

    if (normalized.endsWith("\n")) {
      _outputFlow.tryEmit("$trimmedCmd\r\n")

      if (trimmedCmd == "clear" || trimmedCmd == "cls") {
        _outputFlow.tryEmit("\u001b[2J\u001b[H${promptText()}")
        return
      }

      if (trimmedCmd.startsWith("cd ") || trimmedCmd == "cd") {
        val target = trimmedCmd.removePrefix("cd").trim()
        val nextDir = when {
          target.isEmpty() || target == "~" -> workspaceDir
          target == ".." -> (currentDir.parentFile ?: workspaceDir).let {
            if (it.canonicalPath.startsWith(workspaceDir.canonicalPath)) it else workspaceDir
          }
          else -> File(currentDir, target)
        }
        if (nextDir.exists() && nextDir.isDirectory) {
          currentDir = nextDir
        } else {
          _outputFlow.tryEmit("\u001b[31mcd: $target: No such directory\u001b[0m\r\n")
        }
      }

      // Intercept `node <file>` / `nodejs <file>` ONLY in local backend
      val parts = trimmedCmd.split(Regex("\\s+")).filter { it.isNotEmpty() }
      if (parts.isNotEmpty() && (parts[0] == "node" || parts[0] == "nodejs")) {
        if (parts.size == 1 || parts[1] == "-v" || parts[1] == "--version") {
          _outputFlow.tryEmit("\u001b[90m(running with TitanCode in-app Node runner)\u001b[0m\r\nv20.11.0-titancode\r\n${promptText()}")
          return
        }
        val targetFile = parts[1]
        val relPath = runCatching {
          val resolved = File(currentDir, targetFile).canonicalFile
          if (resolved.path.startsWith(workspaceDir.canonicalPath)) {
            resolved.relativeTo(workspaceDir.canonicalFile).path.replace(File.separatorChar, '/')
          } else targetFile
        }.getOrDefault(targetFile)
        _outputFlow.tryEmit("\u001b[90m(running with TitanCode in-app Node runner)\u001b[0m\r\n")
        onInterceptNode(NodeInterceptRequest(relPath, parts.drop(2)))
        return
      }
    }

    scope.launch {
      try {
        val w = writer ?: return@launch
        w.write(normalized)
        w.flush()
        if (normalized.endsWith("\n")) {
          delay(120)
          _outputFlow.tryEmit(promptText())
        }
      } catch (e: Exception) {
        _outputFlow.tryEmit("\r\n\u001b[31m[Write failed: ${e.message}]\u001b[0m\r\n${promptText()}")
      }
    }
  }

  override fun resize(cols: Int, rows: Int) {
    lastCols = cols
    lastRows = rows
  }

  override fun disconnect() {
    readerJob?.cancel()
    readerJob = null
    runCatching { writer?.close() }
    writer = null
    runCatching { process?.destroy() }
    process = null
    _status.value = TerminalConnectionState.DISCONNECTED
  }

  fun dispose() {
    disconnect()
    scope.cancel()
  }
}

class TermuxBridgeBackend : TerminalBackend {
  override val backendLabel: String = "Termux Bridge (v0.3.x)"

  private val _status = MutableStateFlow(TerminalConnectionState.DISCONNECTED)
  override val status: StateFlow<TerminalConnectionState> = _status.asStateFlow()

  private val _outputFlow = MutableSharedFlow<String>(extraBufferCapacity = 32)
  override val outputFlow: SharedFlow<String> = _outputFlow.asSharedFlow()

  override fun connect(cols: Int, rows: Int) {
    _status.value = TerminalConnectionState.DISCONNECTED
    _outputFlow.tryEmit(
      "\u001b[33m[Termux Bridge — Planned for v0.3.x]\u001b[0m\r\n" +
        "This adapter will forward commands to com.termux.RUN_COMMAND.\r\n" +
        "Use \u001b[36mRemote PTY\u001b[0m or \u001b[32mLocal Shell\u001b[0m in Settings.\r\n"
    )
  }

  override fun write(data: String) {
    _outputFlow.tryEmit("\u001b[90m[Termux Bridge stub received ${data.length} byte(s)]\u001b[0m\r\n")
  }

  override fun resize(cols: Int, rows: Int) = Unit

  override fun disconnect() {
    _status.value = TerminalConnectionState.DISCONNECTED
  }
}
