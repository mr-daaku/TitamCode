package com.example.terminal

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
import kotlinx.coroutines.launch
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
  CONNECTED("Connected"),
  DISCONNECTED("Disconnected"),
  ERROR("Error"),
}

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

  override val backendLabel: String = "PTY WebSocket"

  private val client = OkHttpClient.Builder()
    .readTimeout(0, TimeUnit.MILLISECONDS)
    .pingInterval(20, TimeUnit.SECONDS)
    .build()

  private var webSocket: WebSocket? = null
  private val _status = MutableStateFlow(TerminalConnectionState.DISCONNECTED)
  override val status: StateFlow<TerminalConnectionState> = _status.asStateFlow()

  private val _outputFlow = MutableSharedFlow<String>(extraBufferCapacity = 128)
  override val outputFlow: SharedFlow<String> = _outputFlow.asSharedFlow()

  override fun connect(cols: Int, rows: Int) {
    disconnect()
    _status.value = TerminalConnectionState.CONNECTING
    val cleanUrl = wsUrl.trim()
    if (cleanUrl.isEmpty()) {
      _status.value = TerminalConnectionState.ERROR
      _outputFlow.tryEmit("\r\n\u001b[31m[TitanCode] Terminal WebSocket URL is empty. Configure it in Settings.\u001b[0m\r\n")
      return
    }

    val separator = if (cleanUrl.contains("?")) "&" else "?"
    val encodedToken = runCatching { URLEncoder.encode(token, "UTF-8") }.getOrDefault(token)
    val finalUrl = "${cleanUrl}${separator}token=$encodedToken&cols=$cols&rows=$rows"

    _outputFlow.tryEmit("\u001b[36m[TitanCode] Connecting to $cleanUrl...\u001b[0m\r\n")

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
          _status.value = TerminalConnectionState.CONNECTED
          _outputFlow.tryEmit("\u001b[32m[PTY Connected]\u001b[0m\r\n")
          resize(cols, rows)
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
          _status.value = TerminalConnectionState.DISCONNECTED
          _outputFlow.tryEmit("\r\n\u001b[33m[PTY Closed ($code) $reason]\u001b[0m\r\n")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
          _status.value = TerminalConnectionState.ERROR
          _outputFlow.tryEmit(
            "\r\n\u001b[31m[PTY Connection Failed: ${t.message ?: "unreachable"}]\u001b[0m\r\n" +
              "\u001b[90mTip: Start the companion server (cd server && npm start) or switch to Local Shell (/system/bin/sh) in Settings.\u001b[0m\r\n"
          )
        }
      },
    )
  }

  override fun write(data: String) {
    val payload = JSONObject().put("type", "input").put("data", data).toString()
    webSocket?.send(payload)
  }

  override fun resize(cols: Int, rows: Int) {
    val payload = JSONObject().put("type", "resize").put("cols", cols).put("rows", rows).toString()
    webSocket?.send(payload)
  }

  override fun disconnect() {
    webSocket?.close(1000, "Client closed")
    webSocket = null
    if (_status.value != TerminalConnectionState.ERROR) {
      _status.value = TerminalConnectionState.DISCONNECTED
    }
  }
}

class LocalShellBackend(
  private val workspaceDir: File,
) : TerminalBackend {

  override val backendLabel: String = "Local Shell (Experimental)"

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var process: Process? = null
  private var writer: BufferedWriter? = null
  private var readerJob: Job? = null

  private val _status = MutableStateFlow(TerminalConnectionState.DISCONNECTED)
  override val status: StateFlow<TerminalConnectionState> = _status.asStateFlow()

  private val _outputFlow = MutableSharedFlow<String>(extraBufferCapacity = 256)
  override val outputFlow: SharedFlow<String> = _outputFlow.asSharedFlow()

  override fun connect(cols: Int, rows: Int) {
    disconnect()
    _status.value = TerminalConnectionState.CONNECTING
    readerJob = scope.launch {
      try {
        val pb = ProcessBuilder("/system/bin/sh")
          .directory(workspaceDir.takeIf { it.exists() })
          .redirectErrorStream(true)
        pb.environment()["TERM"] = "xterm-256color"
        pb.environment()["HOME"] = workspaceDir.absolutePath
        pb.environment()["COLUMNS"] = cols.toString()
        pb.environment()["LINES"] = rows.toString()

        val proc = pb.start()
        process = proc
        writer = BufferedWriter(OutputStreamWriter(proc.outputStream))
        _status.value = TerminalConnectionState.CONNECTED
        _outputFlow.tryEmit("\u001b[32m[Local Shell /system/bin/sh active]\u001b[0m\r\n\$ ")

        val stream = proc.inputStream
        val buf = ByteArray(4096)
        while (true) {
          val read = stream.read(buf)
          if (read <= 0) break
          val chunk = String(buf, 0, read, Charsets.UTF_8)
          _outputFlow.tryEmit(chunk)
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

  override fun write(data: String) {
    scope.launch {
      try {
        val w = writer ?: return@launch
        if (data == "\u0003") {
          // Ctrl+C interrupt fallback for non-PTY sh
          _outputFlow.tryEmit("^C\r\n\$ ")
          return@launch
        }
        // Echo typed line nicely for non-PTY Android /system/bin/sh
        val normalized = data.replace("\r", "\n")
        w.write(normalized)
        w.flush()
        if (normalized.endsWith("\n")) {
          _outputFlow.tryEmit("$ $normalized")
        }
      } catch (e: Exception) {
        _outputFlow.tryEmit("\r\n\u001b[31m[Write failed: ${e.message}]\u001b[0m\r\n")
      }
    }
  }

  override fun resize(cols: Int, rows: Int) {
    // Non-PTY ProcessBuilder shell does not support TIOCSWINSZ ioctl in pure JVM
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
        "Use \u001b[36mPTY WebSocket\u001b[0m or \u001b[32mLocal Shell\u001b[0m in Settings for v0.1.0.\r\n"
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
