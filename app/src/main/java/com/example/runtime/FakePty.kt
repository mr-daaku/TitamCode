package com.example.runtime

import java.util.concurrent.BlockingQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * In-memory FakePty implementing PtyProcess & PtyLauncher for deterministic JVM/Robolectric
 * flow-control, ring-buffer, and session lifecycle tests (T06, T07, T15).
 */
class FakePtyLauncher(
  private val onSpawn: (FakePtyProcess, List<String>, Map<String, String>, String) -> Unit = { _, _, _, _ -> },
) : PtyLauncher {
  override val isNativeAvailable: Boolean = true
  val spawned = mutableListOf<FakePtyProcess>()

  override fun spawn(
    argv: List<String>,
    env: Map<String, String>,
    cwd: String,
    cols: Int,
    rows: Int,
  ): PtyProcess {
    val p = FakePtyProcess(argv, env, cwd, cols, rows)
    spawned.add(p)
    onSpawn(p, argv, env, cwd)
    return p
  }
}

class FakePtyProcess(
  val argv: List<String>,
  val env: Map<String, String>,
  val cwd: String,
  @Volatile var cols: Int,
  @Volatile var rows: Int,
) : PtyProcess {
  override val pid: Int = nextPid.getAndIncrement()
  private val outputQueue: BlockingQueue<ByteArray> = LinkedBlockingQueue()
  val receivedInput = StringBuilder()
  val resizeHistory = mutableListOf<Pair<Int, Int>>()
  val signalsReceived = mutableListOf<Int>()
  private val exited = AtomicBoolean(false)
  @Volatile var exitCode: Int = 0
  private var currentChunk: ByteArray = ByteArray(0)
  private var currentOffset = 0

  fun enqueueOutput(bytes: ByteArray) {
    outputQueue.put(bytes)
  }

  fun enqueueText(text: String) {
    enqueueOutput(text.toByteArray(Charsets.UTF_8))
  }

  fun finish(code: Int = 0) {
    exitCode = code
    exited.set(true)
    outputQueue.put(ByteArray(0)) // EOF sentinel
  }

  override fun read(buffer: ByteArray): Int {
    if (currentOffset < currentChunk.size) {
      val count = minOf(buffer.size, currentChunk.size - currentOffset)
      System.arraycopy(currentChunk, currentOffset, buffer, 0, count)
      currentOffset += count
      return count
    }
    val next = if (exited.get() && outputQueue.isEmpty()) {
      return 0
    } else {
      outputQueue.poll(50, TimeUnit.MILLISECONDS) ?: return if (exited.get()) 0 else -2
    }
    if (next.isEmpty() && exited.get()) return 0
    currentChunk = next
    currentOffset = 0
    val count = minOf(buffer.size, currentChunk.size)
    System.arraycopy(currentChunk, 0, buffer, 0, count)
    currentOffset = count
    return count
  }

  override fun write(data: ByteArray): Int {
    synchronized(receivedInput) {
      receivedInput.append(String(data, Charsets.UTF_8))
    }
    return data.size
  }

  override fun resize(cols: Int, rows: Int) {
    this.cols = cols
    this.rows = rows
    synchronized(resizeHistory) {
      resizeHistory.add(cols to rows)
    }
  }

  override fun waitForExit(noHang: Boolean): Int {
    if (exited.get()) return exitCode
    if (noHang) return -1
    while (!exited.get()) {
      Thread.sleep(5)
    }
    return exitCode
  }

  override fun kill(signal: Int) {
    signalsReceived.add(signal)
    finish(128 + signal)
  }

  override fun close() {
    if (!exited.get()) finish(0)
  }

  companion object {
    private val nextPid = AtomicInteger(1000)
  }
}
