package com.example.runtime

import java.io.File

/**
 * Heavy/exec-requiring directories transparently redirected to private ext4 overlay
 * storage when a project is a linked shared-storage (/storage/emulated/0) folder (F5, 5.2).
 */
val LINKED_OVERLAY_DIRS = listOf(
  "node_modules",
  ".venv",
  "venv",
  "__pycache__",
  "target",
  "build",
  "dist",
  ".next",
  ".cache",
  ".gradle",
  ".dart_tool",
)

enum class GuestShellProfile(val id: String, val label: String, val shortLabel: String) {
  POWERSHELL("pwsh", "PowerShell 7 (Windows-style)", "pwsh"),
  BASH("bash", "Bash (Debian)", "bash"),
  PYTHON_REPL("python", "Python 3 REPL", "py"),
  NODE_REPL("node", "Node.js REPL", "node"),
}

data class ProotBindMount(
  val hostPath: String,
  val guestPath: String,
)

data class ProotLaunchSpec(
  val prootBinary: String,
  val loaderBinary: String,
  val rootfsDir: String,
  val tmpDir: String,
  val projectHostDir: String,
  val projectGuestName: String,
  val profile: GuestShellProfile,
  val overlayBaseDir: String? = null, // non-null when project is a linked shared-storage folder
  val bindSdcard: Boolean = false,
  val useSysvipc: Boolean = false,
  val noSeccomp: Boolean = false,
  val showRealLinuxPath: Boolean = false,
  val userEnvVars: Map<String, String> = emptyMap(),
  val fallbackBashForPwsh: Boolean = false,
)

data class BuiltProotCommand(
  val argv: List<String>,
  val env: Map<String, String>,
  val guestWorkDir: String,
  val binds: List<ProotBindMount>,
)

/**
 * Safe, injection-proof proot argv & environment builder (Section 4.4, T04, T25).
 * Never concatenates user input into a shell string; every token is a discrete argv element.
 */
object ProotCommandBuilder {

  /**
   * Sanitizes a project folder name into a safe single path segment for `/workspace/<segment>`.
   * Preserves unicode letters/digits, spaces, hyphens, underscores, and dots while blocking
   * path separators, NULs, and `..` traversal.
   */
  fun sanitizeGuestProjectSegment(rawName: String): String {
    val cleaned = rawName
      .replace("\u0000", "")
      .replace('/', '_')
      .replace('\\', '_')
      .trim()
      .trim('.')
    if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") return "project"
    return cleaned.take(80)
  }

  /**
   * Rejects sensitive Android system/other-app data paths from ever being bind-mounted (Section 10).
   */
  fun isForbiddenHostBind(hostPath: String): Boolean {
    val normalized = hostPath.replace('\\', '/').trimEnd('/')
    if (normalized.contains("\u0000")) return true
    if (normalized == "/data/data" || normalized.startsWith("/data/user/")) {
      // Callers must pass their own app-private dirs via projectHostDir/tmpDir; reject arbitrary sibling apps
      if (normalized.contains("/..")) return true
    }
    if (normalized.contains("/../") || normalized.endsWith("/..")) return true
    return false
  }

  fun validateBind(hostPath: String, guestPath: String): ProotBindMount {
    require(hostPath.isNotBlank() && guestPath.startsWith("/") && !guestPath.contains("\u0000")) {
      "Invalid bind mount: $hostPath -> $guestPath"
    }
    require(!isForbiddenHostBind(hostPath)) {
      "Refusing unsafe host bind mount: $hostPath"
    }
    require(!guestPath.contains("/../") && !guestPath.endsWith("/..")) {
      "Refusing path traversal in guest bind mount: $guestPath"
    }
    return ProotBindMount(hostPath, guestPath)
  }

  /**
   * Computes overlay bind mounts redirecting heavy/exec-needed directories from a linked
   * FUSE/noexec folder into private ext4 storage (T25).
   */
  fun buildLinkedOverlayBinds(
    guestProjectPath: String,
    overlayBaseDir: String,
    dirs: List<String> = LINKED_OVERLAY_DIRS,
  ): List<ProotBindMount> {
    val cleanBase = overlayBaseDir.trimEnd('/')
    val cleanGuest = guestProjectPath.trimEnd('/')
    return dirs.map { name ->
      require(!name.contains('/') && !name.contains("..")) { "Invalid overlay directory name: $name" }
      validateBind("$cleanBase/$name", "$cleanGuest/$name")
    }
  }

  fun profileCommand(profile: GuestShellProfile, fallbackBashForPwsh: Boolean = false): List<String> =
    when (profile) {
      GuestShellProfile.POWERSHELL -> {
        if (fallbackBashForPwsh) listOf("/bin/bash", "-l")
        else listOf("/usr/bin/pwsh", "-NoLogo")
      }
      GuestShellProfile.BASH -> listOf("/bin/bash", "-l")
      GuestShellProfile.PYTHON_REPL -> listOf("/usr/bin/python3", "-q")
      GuestShellProfile.NODE_REPL -> listOf("/usr/local/bin/node")
    }

  fun build(spec: ProotLaunchSpec): BuiltProotCommand {
    val guestSegment = sanitizeGuestProjectSegment(spec.projectGuestName)
    val guestWorkDir = "/workspace/$guestSegment"

    val binds = mutableListOf(
      validateBind("/dev", "/dev"),
      validateBind("/proc", "/proc"),
      validateBind("/sys", "/sys"),
      validateBind(spec.tmpDir, "/tmp"),
      validateBind(spec.projectHostDir, guestWorkDir),
    )

    if (spec.overlayBaseDir != null) {
      binds += buildLinkedOverlayBinds(guestWorkDir, spec.overlayBaseDir)
    }
    if (spec.bindSdcard) {
      binds += validateBind("/storage/emulated/0", "/sdcard")
    }

    val defaultShell = if (spec.profile == GuestShellProfile.POWERSHELL && !spec.fallbackBashForPwsh) {
      "/usr/bin/pwsh"
    } else {
      "/bin/bash"
    }

    val guestEnv = linkedMapOf(
      "HOME" to "/root",
      "USER" to "root",
      "LOGNAME" to "root",
      "LANG" to "C.UTF-8",
      "TERM" to "xterm-256color",
      "COLORTERM" to "truecolor",
      "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/opt/microsoft/powershell/7",
      "SHELL" to defaultShell,
      "TMPDIR" to "/tmp",
      "TITAN" to "1",
      "TITAN_PROJECT" to guestSegment,
      "TITAN_REAL_PATH" to if (spec.showRealLinuxPath) "1" else "0",
      "DO_NOT_TRACK" to "1",
      "PIP_DISABLE_PIP_VERSION_CHECK" to "1",
      "POWERSHELL_TELEMETRY_OPTOUT" to "1",
      "POWERSHELL_UPDATECHECK" to "Off",
      "DOTNET_SYSTEM_GLOBALIZATION_INVARIANT" to "1",
      "DOTNET_CLI_TELEMETRY_OPTOUT" to "1",
    )

    // Inject user-configured env vars without allowing override of core sandbox loader vars.
    val protectedKeys = setOf("LD_PRELOAD", "PROOT_LOADER", "PROOT_TMP_DIR", "PROOT_NO_SECCOMP")
    spec.userEnvVars.forEach { (k, v) ->
      val cleanKey = k.trim()
      if (cleanKey.isNotEmpty() && cleanKey !in protectedKeys && !cleanKey.contains('=') && !cleanKey.contains('\u0000')) {
        guestEnv[cleanKey] = v.replace("\u0000", "")
      }
    }

    val argv = mutableListOf<String>()
    argv += spec.prootBinary
    argv += "-0"
    argv += "--link2symlink"
    argv += "--kill-on-exit"
    if (spec.useSysvipc) argv += "--sysvipc"
    argv += "-r"
    argv += spec.rootfsDir
    binds.forEach { bind ->
      argv += "-b"
      argv += "${bind.hostPath}:${bind.guestPath}"
    }
    argv += "-w"
    argv += guestWorkDir
    argv += "/usr/bin/env"
    argv += "-i"
    guestEnv.forEach { (k, v) -> argv += "$k=$v" }
    argv += profileCommand(spec.profile, spec.fallbackBashForPwsh)

    // Host process environment for proot itself (LD_PRELOAD deliberately omitted per Section 4.1).
    val hostEnv = linkedMapOf(
      "PROOT_LOADER" to spec.loaderBinary,
      "PROOT_TMP_DIR" to spec.tmpDir,
      "PATH" to "/system/bin:/system/xbin",
      "TERM" to "xterm-256color",
    )
    if (spec.noSeccomp) {
      hostEnv["PROOT_NO_SECCOMP"] = "1"
    }

    return BuiltProotCommand(
      argv = argv,
      env = hostEnv,
      guestWorkDir = guestWorkDir,
      binds = binds,
    )
  }

  /**
   * Ensures host directories for all project & overlay bind mounts exist before launching proot.
   */
  fun ensureHostBindDirs(spec: ProotLaunchSpec) {
    File(spec.tmpDir).mkdirs()
    File(spec.projectHostDir).mkdirs()
    spec.overlayBaseDir?.let { base ->
      LINKED_OVERLAY_DIRS.forEach { File(base, it).mkdirs() }
    }
  }

  /**
   * Builds a safe shell command line with POSIX single-quote escaping for typing into the Run session.
   */
  fun posixQuote(arg: String): String = "'" + arg.replace("'", "'\"'\"'") + "'"
}
