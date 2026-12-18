package com.example.terminal

import com.example.BuildConfig
import com.example.fs.NameValidator
import com.example.fs.ValidationResult
import com.example.settings.TitanShellProfile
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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

interface TitanShellHost {
  fun projectName(): String
  fun projectRoot(): File
  fun envVars(): Map<String, String>
  fun gitBranch(): String
  fun changedFiles(): List<Pair<String, String>> // path to status
  fun gitCommit(message: String): String
  fun gitLog(): List<String>
  fun gitDiff(filePath: String?): String
  fun gitCheckoutBranch(branch: String, create: Boolean): String
  fun runNodeFile(relPath: String, args: List<String>, stripTs: Boolean)
  fun runPackFile(packId: String, relPath: String)
  fun listLanguagePacks(): List<String>
  suspend fun installLanguagePack(packId: String): Result<String>
  suspend fun removeLanguagePack(packId: String): String
  suspend fun cloneGitRepo(url: String): String
  fun refreshTree()
}

class TitanShellBackend(
  initialProfile: TitanShellProfile,
  private val host: TitanShellHost,
  private val onInterceptStdin: ((String) -> Boolean)? = null,
) : TerminalBackend {

  override val backendLabel: String = "TitanShell"

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val httpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(45, TimeUnit.SECONDS)
    .build()

  private var profile: TitanShellProfile = initialProfile
  private var currentDir: File = host.projectRoot()
  private val shellEnv = mutableMapOf<String, String>()
  private val commandHistory = mutableListOf<String>()
  private var historyCursor = 0
  private var currentInputBuffer = StringBuilder()
  private var runningJob: Job? = null

  private val _status = MutableStateFlow(TerminalConnectionState.DISCONNECTED)
  override val status: StateFlow<TerminalConnectionState> = _status.asStateFlow()

  private val _outputFlow = MutableSharedFlow<String>(extraBufferCapacity = 512)
  override val outputFlow: SharedFlow<String> = _outputFlow.asSharedFlow()

  fun currentProfile(): TitanShellProfile = profile

  fun switchProfile(next: TitanShellProfile) {
    profile = next
    _outputFlow.tryEmit("\r\n\u001b[36m[Switched profile to ${next.shortLabel}]\u001b[0m\r\n${promptString()}")
  }

  fun historyList(): List<String> = commandHistory.toList()

  fun navigateHistory(delta: Int): String? {
    if (commandHistory.isEmpty()) return null
    historyCursor = (historyCursor + delta).coerceIn(0, commandHistory.size)
    return if (historyCursor == commandHistory.size) "" else commandHistory[historyCursor]
  }

  fun tabComplete(partialLine: String): Pair<String, List<String>> {
    val trimmed = partialLine.trimStart()
    val tokens = splitTokensRaw(trimmed)
    val lastToken = if (partialLine.endsWith(" ") || tokens.isEmpty()) "" else tokens.last()
    val isFirstToken = tokens.size <= 1 && !partialLine.endsWith(" ")

    val candidates = if (isFirstToken) {
      allCommandNames().filter { it.startsWith(lastToken, ignoreCase = true) }
    } else {
      val baseDir = if ('/' in lastToken || '\\' in lastToken) {
        val dirPart = lastToken.replace('\\', '/').substringBeforeLast('/')
        resolveRelative(dirPart) ?: currentDir
      } else currentDir
      val leafPrefix = lastToken.replace('\\', '/').substringAfterLast('/')
      val children = baseDir.listFiles()?.map { if (it.isDirectory) "${it.name}/" else it.name } ?: emptyList()
      val dirPrefix = if ('/' in lastToken.replace('\\', '/')) lastToken.replace('\\', '/').substringBeforeLast('/') + "/" else ""
      children.filter { it.startsWith(leafPrefix, ignoreCase = true) }.map { dirPrefix + it }
    }.sorted()

    if (candidates.size == 1) {
      val completion = candidates.first()
      val replaced = if (lastToken.isEmpty()) partialLine + completion
      else partialLine.dropLast(lastToken.length) + completion
      return replaced to emptyList()
    }
    return partialLine to candidates.take(16)
  }

  fun promptString(): String {
    val root = host.projectRoot()
    val rel = runCatching { currentDir.relativeTo(root).path.replace(File.separatorChar, '/') }.getOrDefault("")
    val cleanRel = rel.takeIf { it != "." } ?: ""
    val proj = host.projectName()
    return when (profile) {
      TitanShellProfile.POWERSHELL -> {
        val winRel = if (cleanRel.isEmpty()) "" else "\\" + cleanRel.replace('/', '\\')
        "\u001b[93mPS C:\\TitanCode\\$proj$winRel>\u001b[0m "
      }
      TitanShellProfile.BASH -> {
        val sub = if (cleanRel.isEmpty()) "" else "/$cleanRel"
        "\u001b[32muser@titan\u001b[0m:\u001b[36m~/$proj$sub\u001b[0m$ "
      }
    }
  }

  override fun connect(cols: Int, rows: Int) {
    currentDir = host.projectRoot().apply { mkdirs() }
    shellEnv.clear()
    shellEnv.putAll(host.envVars())
    _status.value = TerminalConnectionState.CONNECTED
    val banner = when (profile) {
      TitanShellProfile.POWERSHELL ->
        "\u001b[36mTitanShell v${BuildConfig.TITAN_VERSION} (PowerShell profile)\u001b[0m — Type \u001b[33mGet-Help\u001b[0m or \u001b[33mtitan lang list\u001b[0m\r\n"
      TitanShellProfile.BASH ->
        "\u001b[32mTitanShell v${BuildConfig.TITAN_VERSION} (Bash profile)\u001b[0m — Type \u001b[33mhelp\u001b[0m or \u001b[33mtitan lang list\u001b[0m\r\n"
    }
    _outputFlow.tryEmit(banner + promptString())
  }

  override fun write(data: String) {
    when (data) {
      "\u0003" -> { // Ctrl+C
        runningJob?.cancel()
        runningJob = null
        currentInputBuffer.clear()
        _outputFlow.tryEmit("^C\r\n" + promptString())
        return
      }
      "\u000C" -> { // Ctrl+L
        _outputFlow.tryEmit("\u001b[2J\u001b[H" + promptString())
        return
      }
      "\u001b[A" -> {
        val h = navigateHistory(-1)
        if (h != null) {
          currentInputBuffer = StringBuilder(h)
          _outputFlow.tryEmit("\r\n\u001b[90m[history]\u001b[0m $h\r\n" + promptString())
        }
        return
      }
      "\u001b[B" -> {
        val h = navigateHistory(+1)
        if (h != null) {
          currentInputBuffer = StringBuilder(h)
          _outputFlow.tryEmit("\r\n\u001b[90m[history]\u001b[0m $h\r\n" + promptString())
        }
        return
      }
    }

    val normalized = data.replace("\r", "\n")
    if (normalized.endsWith("\n")) {
      val line = (currentInputBuffer.toString() + normalized.dropLast(1)).trim()
      currentInputBuffer.clear()
      if (onInterceptStdin?.invoke(line) == true) {
        _outputFlow.tryEmit("$line\r\n")
        return
      }
      _outputFlow.tryEmit("$line\r\n")
      if (line.isBlank()) {
        _outputFlow.tryEmit(promptString())
        return
      }
      if (commandHistory.lastOrNull() != line) {
        commandHistory.add(line)
      }
      historyCursor = commandHistory.size
      runningJob = scope.launch {
        val (out, handledPrompt) = executeCommandLine(line)
        if (out.isNotEmpty()) _outputFlow.tryEmit(out)
        if (!handledPrompt) _outputFlow.tryEmit(promptString())
      }
    } else {
      currentInputBuffer.append(normalized)
    }
  }

  /**
   * Executes a full line supporting `;`, `&&`, `|`, and `>` / `>>`.
   * Returns (outputText, runnerHandlesPrompt).
   */
  suspend fun executeCommandLine(rawLine: String): Pair<String, Boolean> {
    val sb = StringBuilder()
    var delegated = false
    val segments = splitStatements(rawLine)
    var lastExitOk = true

    for ((connector, stmt) in segments) {
      if (connector == "&&" && !lastExitOk) continue
      val result = executePipeline(stmt.trim())
      if (result.output.isNotEmpty()) sb.append(result.output)
      lastExitOk = result.exitCode == 0
      if (result.delegatedRunner) delegated = true
    }
    return sb.toString() to delegated
  }

  private data class ExecResult(
    val output: String,
    val exitCode: Int = 0,
    val delegatedRunner: Boolean = false,
  )

  private suspend fun executePipeline(stmt: String): ExecResult {
    if (stmt.isBlank()) return ExecResult("")

    // Handle output redirection > or >> at end of statement
    var commandPart = stmt
    var redirectPath: String? = null
    var redirectAppend = false
    val redirMatch = Regex("""^(.*?)\s*(>>|>)\s*("[^"]+"|'[^']+'|\S+)\s*$""").find(stmt)
    if (redirMatch != null) {
      commandPart = redirMatch.groupValues[1].trim()
      redirectAppend = redirMatch.groupValues[2] == ">>"
      redirectPath = redirMatch.groupValues[3].trim('"', '\'')
    }

    val stages = splitOutsideQuotes(commandPart, '|')
    var pipeInput: String? = null
    var lastResult = ExecResult("")
    for (stage in stages) {
      lastResult = executeSingleCommand(stage.trim(), pipeInput)
      pipeInput = stripAnsi(lastResult.output)
    }

    if (redirectPath != null && !lastResult.delegatedRunner) {
      val cleanTarget = redirectPath.replace('\\', '/')
      val targetFile = resolveWriteTarget(cleanTarget)
      if (targetFile == null) {
        return ExecResult("\u001b[31mInvalid output path: $redirectPath\u001b[0m\r\n", 1)
      }
      targetFile.parentFile?.mkdirs()
      val plain = stripAnsi(lastResult.output).replace("\r\n", "\n")
      if (redirectAppend) targetFile.appendText(plain) else targetFile.writeText(plain)
      host.refreshTree()
      return ExecResult("", lastResult.exitCode)
    }
    return lastResult
  }

  private suspend fun executeSingleCommand(rawCmd: String, stdinPipe: String?): ExecResult {
    val expanded = expandEnvVars(rawCmd)
    val args = tokenizeQuoted(expanded)
    if (args.isEmpty()) return ExecResult("")

    // Env assignment in bash: FOO=bar
    if (args.size == 1 && Regex("^[A-Za-z_][A-Za-z0-9_]*=.*").matches(args[0])) {
      val eq = args[0].indexOf('=')
      val k = args[0].substring(0, eq)
      val v = args[0].substring(eq + 1).trim('"', '\'')
      shellEnv[k] = v
      return ExecResult("")
    }

    val cmdRaw = args[0]
    val cmd = cmdRaw.lowercase()
    val rest = args.drop(1)

    return when (cmd) {
      "clear", "cls", "clear-host" -> ExecResult("\u001b[2J\u001b[H")
      "pwd", "get-location" -> {
        val rel = runCatching { currentDir.relativeTo(host.projectRoot()).path.replace(File.separatorChar, '/') }.getOrDefault("")
        val clean = rel.takeIf { it != "." } ?: ""
        val display = if (profile == TitanShellProfile.POWERSHELL) {
          "C:\\TitanCode\\${host.projectName()}" + (if (clean.isEmpty()) "" else "\\" + clean.replace('/', '\\'))
        } else {
          "/TitanCode/${host.projectName()}" + (if (clean.isEmpty()) "" else "/$clean")
        }
        ExecResult("$display\r\n")
      }
      "cd", "set-location" -> {
        val target = rest.firstOrNull() ?: "~"
        val next = resolveTargetDir(target)
        if (next != null && next.exists() && next.isDirectory) {
          currentDir = next
          ExecResult("")
        } else {
          ExecResult("\u001b[31mcd: cannot find path '$target'\u001b[0m\r\n", 1)
        }
      }
      "ls", "dir", "gci", "get-childitem" -> {
        val target = rest.firstOrNull { !it.startsWith("-") }
        val dir = if (target == null) currentDir else resolveTargetDir(target)
        if (dir == null || !dir.exists()) {
          ExecResult("\u001b[31mls: cannot access '$target': No such file or directory\u001b[0m\r\n", 1)
        } else {
          val children = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
          val out = buildString {
            for (c in children) {
              if (c.isDirectory) {
                append("\u001b[34m${c.name}/\u001b[0m\r\n")
              } else {
                append("${c.name}  \u001b[90m(${c.length()} B)\u001b[0m\r\n")
              }
            }
          }
          ExecResult(out)
        }
      }
      "cat", "type", "get-content" -> {
        if (rest.isEmpty() && stdinPipe != null) return ExecResult(stdinPipe)
        if (rest.isEmpty()) return ExecResult("\u001b[31mUsage: $cmdRaw <file>\u001b[0m\r\n", 1)
        val out = StringBuilder()
        var exit = 0
        for (p in expandGlobs(rest)) {
          val f = resolveRelative(p)
          if (f == null || !f.exists() || f.isDirectory) {
            out.append("\u001b[31m$cmdRaw: $p: No such file\u001b[0m\r\n")
            exit = 1
          } else {
            out.append(f.readText().replace("\n", "\r\n"))
            if (!out.endsWith("\r\n")) out.append("\r\n")
          }
        }
        ExecResult(out.toString(), exit)
      }
      "echo", "write-host" -> ExecResult(rest.joinToString(" ") + "\r\n")
      "mkdir", "md" -> {
        if (rest.isEmpty()) return ExecResult("\u001b[31mUsage: mkdir <dir>\u001b[0m\r\n", 1)
        for (name in rest.filter { !it.startsWith("-") }) {
          val f = resolveWriteTarget(name) ?: return ExecResult("\u001b[31mInvalid directory name: $name\u001b[0m\r\n", 1)
          f.mkdirs()
        }
        host.refreshTree()
        ExecResult("")
      }
      "touch", "new-item" -> {
        val names = rest.filter { !it.startsWith("-") }
        if (names.isEmpty()) return ExecResult("\u001b[31mUsage: $cmdRaw <path>\u001b[0m\r\n", 1)
        for (name in names) {
          val f = resolveWriteTarget(name) ?: return ExecResult("\u001b[31mInvalid file name: $name\u001b[0m\r\n", 1)
          if (rest.contains("-ItemType") && rest.any { it.equals("Directory", ignoreCase = true) }) {
            f.mkdirs()
          } else {
            f.parentFile?.mkdirs()
            if (!f.exists()) f.writeText("")
          }
        }
        host.refreshTree()
        ExecResult("")
      }
      "set-content", "out-file" -> {
        val path = rest.firstOrNull { !it.startsWith("-") } ?: return ExecResult("\u001b[31mUsage: $cmdRaw <file> <text>\u001b[0m\r\n", 1)
        val content = stdinPipe ?: rest.drop(1).joinToString(" ")
        val f = resolveWriteTarget(path) ?: return ExecResult("\u001b[31mInvalid path: $path\u001b[0m\r\n", 1)
        f.parentFile?.mkdirs()
        f.writeText(content)
        host.refreshTree()
        ExecResult("")
      }
      "add-content" -> {
        val path = rest.firstOrNull { !it.startsWith("-") } ?: return ExecResult("\u001b[31mUsage: Add-Content <file> <text>\u001b[0m\r\n", 1)
        val content = stdinPipe ?: rest.drop(1).joinToString(" ")
        val f = resolveWriteTarget(path) ?: return ExecResult("\u001b[31mInvalid path: $path\u001b[0m\r\n", 1)
        f.parentFile?.mkdirs()
        f.appendText(content + "\n")
        host.refreshTree()
        ExecResult("")
      }
      "rm", "del", "remove-item" -> {
        val targets = expandGlobs(rest.filter { !it.startsWith("-") })
        if (targets.isEmpty()) return ExecResult("\u001b[31mUsage: $cmdRaw <path>\u001b[0m\r\n", 1)
        for (t in targets) {
          val f = resolveRelative(t)
          if (f != null && f.exists() && f.canonicalPath != host.projectRoot().canonicalPath) {
            f.deleteRecursively()
          } else {
            return ExecResult("\u001b[31m$cmdRaw: cannot remove '$t': No such path\u001b[0m\r\n", 1)
          }
        }
        host.refreshTree()
        ExecResult("")
      }
      "cp", "copy-item" -> {
        val paths = rest.filter { !it.startsWith("-") }
        if (paths.size < 2) return ExecResult("\u001b[31mUsage: $cmdRaw <src> <dst>\u001b[0m\r\n", 1)
        val src = resolveRelative(paths[0]) ?: return ExecResult("\u001b[31mcp: '${paths[0]}' not found\u001b[0m\r\n", 1)
        val dstRaw = resolveWriteTarget(paths[1]) ?: return ExecResult("\u001b[31mcp: invalid destination '${paths[1]}'\u001b[0m\r\n", 1)
        val finalDst = if (dstRaw.exists() && dstRaw.isDirectory) File(dstRaw, src.name) else dstRaw
        if (src.isDirectory) src.copyRecursively(finalDst, overwrite = true) else {
          finalDst.parentFile?.mkdirs()
          src.copyTo(finalDst, overwrite = true)
        }
        host.refreshTree()
        ExecResult("")
      }
      "mv", "move-item", "rename-item", "ren" -> {
        val paths = rest.filter { !it.startsWith("-") }
        if (paths.size < 2) return ExecResult("\u001b[31mUsage: $cmdRaw <src> <dst>\u001b[0m\r\n", 1)
        val src = resolveRelative(paths[0]) ?: return ExecResult("\u001b[31mmv: '${paths[0]}' not found\u001b[0m\r\n", 1)
        val dstRaw = resolveWriteTarget(paths[1]) ?: return ExecResult("\u001b[31mmv: invalid destination '${paths[1]}'\u001b[0m\r\n", 1)
        val finalDst = if (dstRaw.exists() && dstRaw.isDirectory) File(dstRaw, src.name) else dstRaw
        finalDst.parentFile?.mkdirs()
        if (src.isDirectory) {
          src.copyRecursively(finalDst, overwrite = true)
          src.deleteRecursively()
        } else {
          src.copyTo(finalDst, overwrite = true)
          src.delete()
        }
        host.refreshTree()
        ExecResult("")
      }
      "test-path" -> {
        val target = rest.firstOrNull() ?: return ExecResult("False\r\n", 1)
        val exists = resolveRelative(target)?.exists() == true
        ExecResult(if (exists) "True\r\n" else "False\r\n", if (exists) 0 else 1)
      }
      "head", "tail" -> {
        val count = rest.indexOf("-n").let { idx -> if (idx >= 0) rest.getOrNull(idx + 1)?.toIntOrNull() ?: 10 else 10 }
        val fileArg = rest.lastOrNull { !it.startsWith("-") && it.toIntOrNull() == null }
        val lines = when {
          fileArg != null -> resolveRelative(fileArg)?.takeIf { it.isFile }?.readLines()
            ?: return ExecResult("\u001b[31m$cmdRaw: '$fileArg' not found\u001b[0m\r\n", 1)
          stdinPipe != null -> stdinPipe.lines()
          else -> return ExecResult("\u001b[31mUsage: $cmdRaw [-n N] <file>\u001b[0m\r\n", 1)
        }
        val slice = if (cmd == "head") lines.take(count) else lines.takeLast(count)
        ExecResult(slice.joinToString("\r\n") + if (slice.isEmpty()) "" else "\r\n")
      }
      "grep", "select-string", "sls" -> {
        val pattern = rest.firstOrNull { !it.startsWith("-") } ?: return ExecResult("\u001b[31mUsage: $cmdRaw <pattern> [file...]\u001b[0m\r\n", 1)
        val ignoreCase = rest.any { it == "-i" || it == "-CaseSensitive" }
        val regex = runCatching {
          Regex(pattern, if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())
        }.getOrElse { return ExecResult("\u001b[31mInvalid regex: ${it.message}\u001b[0m\r\n", 1) }

        val files = expandGlobs(rest.filter { !it.startsWith("-") && it != pattern })
        val out = StringBuilder()
        if (files.isEmpty() && stdinPipe != null) {
          stdinPipe.lineSequence().forEachIndexed { idx, line ->
            if (regex.containsMatchIn(line)) out.append("${idx + 1}:$line\r\n")
          }
        } else {
          for (p in files) {
            val f = resolveRelative(p) ?: continue
            if (f.isFile) {
              f.readLines().forEachIndexed { idx, line ->
                if (regex.containsMatchIn(line)) out.append("\u001b[35m$p\u001b[0m:\u001b[32m${idx + 1}\u001b[0m:$line\r\n")
              }
            }
          }
        }
        ExecResult(out.toString(), if (out.isEmpty()) 1 else 0)
      }
      "wc" -> {
        val fileArg = rest.firstOrNull { !it.startsWith("-") }
        val text = if (fileArg != null) {
          resolveRelative(fileArg)?.takeIf { it.isFile }?.readText()
            ?: return ExecResult("\u001b[31mwc: $fileArg: No such file\u001b[0m\r\n", 1)
        } else stdinPipe ?: ""
        val lines = if (text.isEmpty()) 0 else text.count { it == '\n' } + if (text.endsWith('\n')) 0 else 1
        val words = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
        val bytes = text.toByteArray().size
        ExecResult("  $lines  $words  $bytes${if (fileArg != null) " $fileArg" else ""}\r\n")
      }
      "find" -> {
        val root = currentDir
        val out = StringBuilder()
        val filterName = rest.indexOf("-name").let { if (it >= 0) rest.getOrNull(it + 1) else null }
        val globRegex = filterName?.let { Regex("^" + Regex.escape(it).replace("\\*", ".*").replace("\\?", ".") + "$") }
        root.walkTopDown().forEach { f ->
          val rel = f.relativeTo(currentDir).path.replace(File.separatorChar, '/')
          if (rel.isNotEmpty() && !rel.startsWith(".titan_git_meta")) {
            if (globRegex == null || globRegex.matches(f.name)) {
              out.append("./$rel\r\n")
            }
          }
        }
        ExecResult(out.toString())
      }
      "tree" -> {
        val out = StringBuilder(".\r\n")
        fun walk(dir: File, prefix: String) {
          val kids = dir.listFiles()?.filter { it.name != ".titan_git_meta" }
            ?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: return
          kids.forEachIndexed { idx, child ->
            val last = idx == kids.lastIndex
            val branch = if (last) "└── " else "├── "
            out.append("$prefix$branch${child.name}${if (child.isDirectory) "/" else ""}\r\n")
            if (child.isDirectory) {
              walk(child, prefix + if (last) "    " else "│   ")
            }
          }
        }
        walk(currentDir, "")
        ExecResult(out.toString())
      }
      "export" -> {
        for (item in rest) {
          val eq = item.indexOf('=')
          if (eq > 0) shellEnv[item.substring(0, eq)] = item.substring(eq + 1).trim('"', '\'')
        }
        ExecResult("")
      }
      "env", "get-childitem env:" -> {
        val merged = host.envVars() + shellEnv
        val out = merged.entries.joinToString("") { (k, v) -> "$k=$v\r\n" }
        ExecResult(out)
      }
      "history" -> {
        val out = commandHistory.mapIndexed { idx, h -> "${idx + 1}  $h\r\n" }.joinToString("")
        ExecResult(out)
      }
      "which" -> {
        val target = rest.firstOrNull() ?: return ExecResult("", 1)
        if (target.lowercase() in allCommandNames()) ExecResult("/titanshell/bin/$target\r\n")
        else ExecResult("$target not found\r\n", 1)
      }
      "date", "get-date" -> {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.getDefault()).format(Date())
        ExecResult("$now\r\n")
      }
      "sleep" -> {
        val sec = rest.firstOrNull()?.toDoubleOrNull()?.coerceIn(0.0, 10.0) ?: 1.0
        delay((sec * 1000).toLong())
        ExecResult("")
      }
      "true" -> ExecResult("", 0)
      "false" -> ExecResult("", 1)
      "exit" -> ExecResult("\u001b[90m[Use terminal tab Close to terminate session]\u001b[0m\r\n", 0)
      "help", "get-help" -> ExecResult(
        "\u001b[36mTitanShell Built-in Commands (${profile.shortLabel}):\u001b[0m\r\n" +
          "  Files: ls/dir/Get-ChildItem, cd/Set-Location, pwd/Get-Location, cat/Get-Content,\r\n" +
          "         mkdir, touch/New-Item, rm/del/Remove-Item, cp/Copy-Item, mv/Move-Item,\r\n" +
          "         Set-Content, Add-Content, Test-Path, grep/Select-String, find, tree, wc\r\n" +
          "  Runtimes: node, ts-node, npm (init/install/run), npx, python, sqlite3, curl\r\n" +
          "  Git & Packs: git (init/status/add/commit/log/diff/branch/checkout/clone), titan lang ...\r\n"
      )
      "curl" -> handleCurl(rest)
      "node", "nodejs" -> handleNode(rest, stripTs = false)
      "ts-node" -> handleNode(rest, stripTs = true)
      "npm" -> handleNpm(rest)
      "npx" -> handleNpx(rest)
      "python", "python3" -> handlePackCommand("python", "Python 3", rest)
      "sqlite3" -> handlePackCommand("sqlite", "SQLite", rest)
      "git" -> handleGit(rest)
      "titan" -> handleTitan(rest)
      else -> {
        val suggestion = closestCommand(cmd)
        val hint = buildString {
          append("\u001b[31m$cmdRaw: command not found.\u001b[0m")
          if (suggestion != null) append(" Did you mean \u001b[33m$suggestion\u001b[0m?")
          append("\r\n\u001b[90mTip: Run `titan lang list` for offline packs or configure Remote PTY in Settings.\u001b[0m\r\n")
        }
        ExecResult(hint, 127)
      }
    }
  }

  private fun handleNode(args: List<String>, stripTs: Boolean): ExecResult {
    if (args.isEmpty() || args[0] == "-v" || args[0] == "--version") {
      return ExecResult("v20.12.0-titancode (in-app runner)\r\n")
    }
    val target = args[0]
    val file = resolveRelative(target)
    if (file == null || !file.exists() || !file.isFile) {
      return ExecResult("\u001b[31mError: Cannot find module '$target'\u001b[0m\r\n", 1)
    }
    val rel = file.relativeTo(host.projectRoot()).path.replace(File.separatorChar, '/')
    host.runNodeFile(rel, args.drop(1), stripTs)
    return ExecResult("\u001b[90m[NodeRunner] Executing $rel...\u001b[0m\r\n", 0, delegatedRunner = true)
  }

  private suspend fun handleNpm(args: List<String>): ExecResult {
    if (args.isEmpty()) return ExecResult("Usage: npm <init|install|run|list>\r\n", 1)
    return when (args[0].lowercase()) {
      "init" -> {
        val pkgFile = File(host.projectRoot(), "package.json")
        if (pkgFile.exists()) return ExecResult("\u001b[33mpackage.json already exists.\u001b[0m\r\n")
        val pkg = JSONObject()
          .put("name", NameValidator.sanitizeFolderSlug(host.projectName()))
          .put("version", "1.0.0")
          .put("type", "module")
          .put("scripts", JSONObject().put("start", "node index.mjs"))
        pkgFile.writeText(pkg.toString(2) + "\n")
        host.refreshTree()
        ExecResult("\u001b[32mCreated package.json\u001b[0m\r\n")
      }
      "i", "install" -> {
        val pkgs = args.drop(1).filter { !it.startsWith("-") }
        if (pkgs.isEmpty()) return ExecResult("Checked package.json dependencies.\r\n")
        val out = StringBuilder()
        for (pkgName in pkgs) {
          val safePkg = pkgName.trim()
          val url = "https://esm.sh/$safePkg"
          val res = runCatching {
            val req = Request.Builder().url(url).header("User-Agent", "TitanCode/0.1.2").build()
            httpClient.newCall(req).execute().use { resp ->
              if (!resp.isSuccessful) error("HTTP ${resp.code}")
              resp.body?.string() ?: ""
            }
          }
          res.onSuccess { code ->
            val modDir = File(host.projectRoot(), "node_modules/$safePkg").apply { mkdirs() }
            File(modDir, "index.js").writeText(code)
            out.append("\u001b[32m+ $safePkg\u001b[0m saved to node_modules/$safePkg/index.js\r\n")
          }.onFailure { err ->
            out.append("\u001b[31mnpm ERR!\u001b[0m Failed to install '$safePkg' from esm.sh (${err.message})\r\n")
          }
        }
        host.refreshTree()
        ExecResult(out.toString())
      }
      "run" -> {
        val scriptName = args.getOrNull(1) ?: return ExecResult("Usage: npm run <script>\r\n", 1)
        val pkgFile = File(host.projectRoot(), "package.json")
        if (!pkgFile.exists()) return ExecResult("\u001b[31mpackage.json not found.\u001b[0m\r\n", 1)
        val scripts = JSONObject(pkgFile.readText()).optJSONObject("scripts")
        val cmd = scripts?.optString(scriptName, "") ?: ""
        if (cmd.isBlank()) return ExecResult("\u001b[31mMissing script: \"$scriptName\"\u001b[0m\r\n", 1)
        val (out, delegated) = executeCommandLine(cmd)
        ExecResult(out, 0, delegated)
      }
      "list", "ls" -> {
        val mods = File(host.projectRoot(), "node_modules").listFiles()?.map { it.name } ?: emptyList()
        if (mods.isEmpty()) ExecResult("(empty node_modules)\r\n")
        else ExecResult(mods.joinToString("") { "├── $it\r\n" })
      }
      else -> ExecResult("\u001b[33mnpm ${args[0]}: use init, install, run, or list.\u001b[0m\r\n", 1)
    }
  }

  private fun handleNpx(args: List<String>): ExecResult {
    val tool = args.firstOrNull() ?: return ExecResult("Usage: npx <tool> [args]\r\n", 1)
    return when (tool.lowercase()) {
      "ts-node" -> handleNode(args.drop(1), stripTs = true)
      else -> ExecResult("\u001b[33mnpx '$tool': connect Remote PTY for full npm binaries.\u001b[0m\r\n", 1)
    }
  }

  private fun handlePackCommand(packId: String, label: String, args: List<String>): ExecResult {
    val fileArg = args.firstOrNull { !it.startsWith("-") }
      ?: return ExecResult("Usage: $packId <file>\r\n", 1)
    val f = resolveRelative(fileArg)
      ?: return ExecResult("\u001b[31mFile not found: $fileArg\u001b[0m\r\n", 1)
    val rel = f.relativeTo(host.projectRoot()).path.replace(File.separatorChar, '/')
    host.runPackFile(packId, rel)
    return ExecResult("\u001b[90m[$label] Running $rel...\u001b[0m\r\n", 0, delegatedRunner = true)
  }

  private suspend fun handleGit(args: List<String>): ExecResult {
    val sub = args.firstOrNull()?.lowercase() ?: "status"
    return when (sub) {
      "init" -> {
        File(host.projectRoot(), ".titan_git_meta").mkdirs()
        ExecResult("Initialized TitanCode git repository on branch '${host.gitBranch()}'.\r\n")
      }
      "status" -> {
        val changes = host.changedFiles()
        val out = buildString {
          append("On branch \u001b[36m${host.gitBranch()}\u001b[0m\r\n")
          if (changes.isEmpty()) append("nothing to commit, working tree clean\r\n")
          else {
            append("Changes:\r\n")
            changes.forEach { (p, st) -> append("  \u001b[33m$st  $p\u001b[0m\r\n") }
          }
        }
        ExecResult(out)
      }
      "add" -> ExecResult("\u001b[32mStaged changes in working tree.\u001b[0m\r\n")
      "commit" -> {
        val mIdx = args.indexOf("-m")
        val msg = if (mIdx >= 0) args.getOrNull(mIdx + 1) else null
        if (msg.isNullOrBlank()) return ExecResult("\u001b[31mUsage: git commit -m \"message\"\u001b[0m\r\n", 1)
        val res = host.gitCommit(msg)
        ExecResult("\u001b[32m$res\u001b[0m\r\n")
      }
      "log" -> {
        val logs = host.gitLog()
        if (logs.isEmpty()) ExecResult("No commits yet.\r\n")
        else ExecResult(logs.joinToString("") { "$it\r\n" })
      }
      "diff" -> ExecResult(host.gitDiff(args.getOrNull(1)) + "\r\n")
      "branch" -> ExecResult("* \u001b[32m${host.gitBranch()}\u001b[0m\r\n")
      "checkout" -> {
        val create = args.contains("-b")
        val branchName = args.lastOrNull { !it.startsWith("-") }
          ?: return ExecResult("\u001b[31mUsage: git checkout [-b] <branch>\u001b[0m\r\n", 1)
        ExecResult(host.gitCheckoutBranch(branchName, create) + "\r\n")
      }
      "clone" -> {
        val url = args.getOrNull(1) ?: return ExecResult("\u001b[31mUsage: git clone <https-url>\u001b[0m\r\n", 1)
        runCatching { host.cloneGitRepo(url) }
          .fold(
            onSuccess = { msg -> ExecResult("\u001b[32m$msg\u001b[0m\r\n") },
            onFailure = { err -> ExecResult("\u001b[31mgit clone failed: ${err.message}\u001b[0m\r\n", 1) },
          )
      }
      else -> ExecResult("\u001b[33mgit $sub: supported commands: init, status, add, commit, log, diff, branch, checkout, clone.\u001b[0m\r\n", 1)
    }
  }

  private suspend fun handleTitan(args: List<String>): ExecResult {
    val sub = args.firstOrNull()?.lowercase() ?: "version"
    return when (sub) {
      "version", "-v", "--version" -> ExecResult("TitanCode v${BuildConfig.TITAN_VERSION}\r\n")
      "lang" -> {
        when (args.getOrNull(1)?.lowercase()) {
          "list", null -> ExecResult(host.listLanguagePacks().joinToString("") { "$it\r\n" })
          "install" -> {
            val id = args.getOrNull(2)?.lowercase() ?: return ExecResult("Usage: titan lang install <id>\r\n", 1)
            host.installLanguagePack(id).fold(
              onSuccess = { ExecResult("\u001b[32m$it\u001b[0m\r\n") },
              onFailure = { ExecResult("\u001b[31m${it.message}\u001b[0m\r\n", 1) },
            )
          }
          "remove" -> {
            val id = args.getOrNull(2)?.lowercase() ?: return ExecResult("Usage: titan lang remove <id>\r\n", 1)
            ExecResult(host.removeLanguagePack(id) + "\r\n")
          }
          else -> ExecResult("Usage: titan lang <list|install|remove> [id]\r\n", 1)
        }
      }
      else -> ExecResult("Usage: titan <version|lang>\r\n")
    }
  }

  private fun handleCurl(args: List<String>): ExecResult {
    val url = args.lastOrNull { it.startsWith("http://") || it.startsWith("https://") }
      ?: return ExecResult("\u001b[31mUsage: curl <https://url>\u001b[0m\r\n", 1)
    return runCatching {
      val req = Request.Builder().url(url).header("User-Agent", "TitanCode/${BuildConfig.TITAN_VERSION}").build()
      httpClient.newCall(req).execute().use { resp ->
        val body = resp.body?.string() ?: ""
        ExecResult(body.take(8192).replace("\n", "\r\n") + "\r\n", if (resp.isSuccessful) 0 else 1)
      }
    }.getOrElse { ExecResult("\u001b[31mcurl: ${it.message}\u001b[0m\r\n", 1) }
  }

  private fun resolveTargetDir(target: String): File? {
    val root = host.projectRoot().canonicalFile
    val clean = target.replace('\\', '/')
    val candidate = when {
      clean == "~" || clean == "/" -> root
      clean.startsWith("~/") -> File(root, clean.removePrefix("~/"))
      else -> File(currentDir, clean)
    }.canonicalFile
    return if (candidate == root || candidate.path.startsWith(root.path + File.separator)) candidate else null
  }

  private fun resolveRelative(rel: String): File? {
    val root = host.projectRoot().canonicalFile
    val clean = rel.replace('\\', '/').trimStart('/')
    val candidate = File(currentDir, clean).canonicalFile
    return if (candidate == root || candidate.path.startsWith(root.path + File.separator)) candidate else null
  }

  private fun resolveWriteTarget(rel: String): File? {
    val clean = rel.replace('\\', '/').trim()
    val leaf = clean.substringAfterLast('/')
    if (NameValidator.validateEntryName(leaf) !is ValidationResult.Valid) return null
    val root = host.projectRoot().canonicalFile
    val candidate = File(currentDir, clean).canonicalFile
    return if (candidate.path.startsWith(root.path + File.separator)) candidate else null
  }

  private fun expandGlobs(tokens: List<String>): List<String> {
    val out = mutableListOf<String>()
    for (tok in tokens) {
      if ('*' in tok || '?' in tok) {
        val regex = Regex("^" + Regex.escape(tok).replace("\\*", ".*").replace("\\?", ".") + "$")
        val matches = currentDir.listFiles()?.filter { regex.matches(it.name) }?.map { it.name } ?: emptyList()
        if (matches.isEmpty()) out.add(tok) else out.addAll(matches.sorted())
      } else {
        out.add(tok)
      }
    }
    return out
  }

  private fun expandEnvVars(input: String): String {
    val merged = host.envVars() + shellEnv
    var out = input.replace("\$PWD", currentDir.relativeTo(host.projectRoot()).path.ifEmpty { "." })
    out = Regex("\\\$env:([A-Za-z_][A-Za-z0-9_]*)").replace(out) { m ->
      merged[m.groupValues[1]] ?: ""
    }
    out = Regex("\\\$([A-Za-z_][A-Za-z0-9_]*)").replace(out) { m ->
      merged[m.groupValues[1]] ?: ""
    }
    return out
  }

  private fun splitStatements(input: String): List<Pair<String, String>> {
    val result = mutableListOf<Pair<String, String>>()
    var current = StringBuilder()
    var connector = ";"
    var inSingle = false
    var inDouble = false
    var i = 0
    while (i < input.length) {
      val c = input[i]
      if (c == '\'' && !inDouble) { inSingle = !inSingle; current.append(c); i++; continue }
      if (c == '"' && !inSingle) { inDouble = !inDouble; current.append(c); i++; continue }
      if (!inSingle && !inDouble) {
        if (c == ';') {
          result.add(connector to current.toString())
          current = StringBuilder()
          connector = ";"
          i++; continue
        }
        if (c == '&' && i + 1 < input.length && input[i + 1] == '&') {
          result.add(connector to current.toString())
          current = StringBuilder()
          connector = "&&"
          i += 2; continue
        }
      }
      current.append(c)
      i++
    }
    result.add(connector to current.toString())
    return result
  }

  private fun splitOutsideQuotes(input: String, delimiter: Char): List<String> {
    val list = mutableListOf<String>()
    val cur = StringBuilder()
    var inSingle = false
    var inDouble = false
    for (c in input) {
      when {
        c == '\'' && !inDouble -> { inSingle = !inSingle; cur.append(c) }
        c == '"' && !inSingle -> { inDouble = !inDouble; cur.append(c) }
        c == delimiter && !inSingle && !inDouble -> { list.add(cur.toString()); cur.clear() }
        else -> cur.append(c)
      }
    }
    list.add(cur.toString())
    return list
  }

  private fun tokenizeQuoted(input: String): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var inSingle = false
    var inDouble = false
    var hasToken = false
    for (c in input) {
      when {
        c == '\'' && !inDouble -> { inSingle = !inSingle; hasToken = true }
        c == '"' && !inSingle -> { inDouble = !inDouble; hasToken = true }
        c.isWhitespace() && !inSingle && !inDouble -> {
          if (hasToken) { out.add(cur.toString()); cur.clear(); hasToken = false }
        }
        else -> { cur.append(c); hasToken = true }
      }
    }
    if (hasToken) out.add(cur.toString())
    return out
  }

  private fun splitTokensRaw(input: String): List<String> =
    input.split(Regex("\\s+")).filter { it.isNotEmpty() }

  private fun stripAnsi(text: String): String =
    text.replace(Regex("\u001b\\[[0-9;?]*[A-Za-z]"), "")

  private fun allCommandNames(): List<String> = listOf(
    "ls", "dir", "gci", "get-childitem", "cd", "set-location", "pwd", "get-location",
    "cat", "type", "get-content", "set-content", "add-content", "out-file",
    "mkdir", "touch", "new-item", "rm", "del", "remove-item", "cp", "copy-item",
    "mv", "move-item", "rename-item", "test-path", "clear", "cls", "clear-host",
    "echo", "write-host", "grep", "select-string", "sls", "head", "tail", "wc",
    "find", "tree", "export", "env", "history", "which", "date", "get-date", "sleep",
    "help", "get-help", "curl", "node", "ts-node", "npm", "npx", "python", "sqlite3",
    "git", "titan",
  )

  private fun closestCommand(cmd: String): String? =
    allCommandNames().minByOrNull { levenshtein(cmd, it) }?.takeIf { levenshtein(cmd, it) <= 2 }

  private fun levenshtein(a: String, b: String): Int {
    val dp = Array(a.length + 1) { IntArray(b.length + 1) }
    for (i in 0..a.length) dp[i][0] = i
    for (j in 0..b.length) dp[0][j] = j
    for (i in 1..a.length) {
      for (j in 1..b.length) {
        val cost = if (a[i - 1] == b[j - 1]) 0 else 1
        dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost)
      }
    }
    return dp[a.length][b.length]
  }

  override fun resize(cols: Int, rows: Int) = Unit

  override fun disconnect() {
    runningJob?.cancel()
    runningJob = null
    _status.value = TerminalConnectionState.DISCONNECTED
  }

  fun dispose() {
    disconnect()
    scope.cancel()
  }
}
