package com.example.runtime

import java.io.IOException

/**
 * Contract representing a spawned PTY process (backed by libtitanpty.so on device,
 * or FakePty in JVM/Robolectric tests).
 */
interface PtyProcess {
  val pid: Int
  fun read(buffer: ByteArray): Int
  fun write(data: ByteArray): Int
  fun resize(cols: Int, rows: Int)
  fun waitForExit(noHang: Boolean = false): Int
  fun kill(signal: Int = SIGTERM)
  fun close()

  companion object {
    const val SIGINT = 2
    const val SIGKILL = 9
    const val SIGTERM = 15
    const val SIGHUP = 1
  }
}

/**
 * Spawner interface corresponding to the TitanRuntime native plugin layer.
 */
interface PtyLauncher {
  val isNativeAvailable: Boolean
  fun spawn(
    argv: List<String>,
    env: Map<String, String>,
    cwd: String,
    cols: Int,
    rows: Int,
  ): PtyProcess
}

/**
 * JNI binding to libtitanpty.so shipped inside jniLibs/<abi>/ with 16 KB ELF alignment.
 */
object TitanPtyNative : PtyLauncher {
  private val loaded: Boolean = try {
    System.loadLibrary("titanpty")
    true
  } catch (_: UnsatisfiedLinkError) {
    false
  }

  override val isNativeAvailable: Boolean
    get() = loaded

  @Throws(IOException::class)
  private external fun nativeForkPty(
    argv: Array<String>,
    env: Array<String>,
    cwd: String,
    cols: Int,
    rows: Int,
  ): IntArray

  private external fun nativeResize(masterFd: Int, pid: Int, cols: Int, rows: Int): Int
  private external fun nativeRead(masterFd: Int, buffer: ByteArray): Int
  private external fun nativeWrite(masterFd: Int, data: ByteArray, length: Int): Int
  private external fun nativeWaitPid(pid: Int, noHang: Boolean): Int
  private external fun nativeKill(pid: Int, sig: Int)
  private external fun nativeClose(masterFd: Int)

  override fun spawn(
    argv: List<String>,
    env: Map<String, String>,
    cwd: String,
    cols: Int,
    rows: Int,
  ): PtyProcess {
    if (!loaded) {
      throw IOException("libtitanpty.so is not bundled in this build. Compile native libraries via scripts/build-native.sh.")
    }
    val envArray = env.entries.map { (k, v) -> "$k=$v" }.toTypedArray()
    val pair = nativeForkPty(argv.toTypedArray(), envArray, cwd, cols, rows)
    val fd = pair[0]
    val childPid = pair[1]
    return object : PtyProcess {
      @Volatile private var closed = false
      override val pid: Int = childPid

      override fun read(buffer: ByteArray): Int =
        if (closed) 0 else nativeRead(fd, buffer)

      override fun write(data: ByteArray): Int =
        if (closed) -1 else nativeWrite(fd, data, data.size)

      override fun resize(cols: Int, rows: Int) {
        if (!closed) nativeResize(fd, childPid, cols, rows)
      }

      override fun waitForExit(noHang: Boolean): Int =
        nativeWaitPid(childPid, noHang)

      override fun kill(signal: Int) {
        nativeKill(childPid, signal)
      }

      override fun close() {
        if (!closed) {
          closed = true
          nativeClose(fd)
        }
      }
    }
  }
}

/**
 * ProcessBuilder-backed fallback PTY adapter (no raw tty ioctls) used only for
 * Android failsafe /system/bin/sh when libtitanpty.so or libproot.so is unavailable.
 */
class PipeFallbackProcess(
  private val process: Process,
) : PtyProcess {
  override val pid: Int = -1
  private val input = process.inputStream
  private val output = process.outputStream
  @Volatile private var closed = false

  override fun read(buffer: ByteArray): Int = try {
    if (closed) 0 else input.read(buffer).coerceAtLeast(0)
  } catch (_: Exception) {
    0
  }

  override fun write(data: ByteArray): Int = try {
    if (closed) return -1
    output.write(data)
    output.flush()
    data.size
  } catch (_: Exception) {
    -1
  }

  override fun resize(cols: Int, rows: Int) = Unit

  override fun waitForExit(noHang: Boolean): Int = try {
    if (noHang) {
      if (process.isAlive) -1 else process.exitValue()
    } else {
      process.waitFor()
    }
  } catch (_: Exception) {
    1
  }

  override fun kill(signal: Int) {
    if (signal == PtyProcess.SIGKILL) process.destroyForcibly() else process.destroy()
  }

  override fun close() {
    closed = true
    runCatching { output.close() }
    runCatching { input.close() }
    runCatching { process.destroy() }
  }
}
