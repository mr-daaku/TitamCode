package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.run.NodeRunner
import com.example.run.RunnerEvent
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NodeRunnerEventLoopTest {

  private data class HarnessResult(
    val exitCode: Int,
    val logs: List<Triple<String, String, Boolean>>,
    val elapsedMs: Long,
    val timedOut: Boolean = false,
  )

  private fun extractWorkerSource(entryFile: String, code: String): Pair<String, String> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val runner = NodeRunner(context)
    val payloadJson = JSONObject()
      .put("entryFile", entryFile)
      .put("code", code)
      .put("files", JSONObject().put(entryFile, code))
      .put("env", JSONObject())
      .put("argv", JSONArray(listOf("node", entryFile)))
      .put("stripTs", false)
      .toString()

    val html = runner.buildHostHtml(payloadJson)
    val startIdx = html.indexOf("function workerEntry()")
    val endIdx = html.indexOf("  let worker = null;")
    assertTrue("workerEntry not found in host HTML", startIdx >= 0 && endIdx > startIdx)
    val workerFnSrc = html.substring(startIdx, endIdx).trim()
    return workerFnSrc to payloadJson
  }

  private fun runWorkerInNode(
    entryFile: String,
    code: String,
    stdinAnswers: List<String> = emptyList(),
    timeoutSeconds: Long = 15,
  ): HarnessResult {
    val (workerFnSrc, payloadJson) = extractWorkerSource(entryFile, code)
    val driverFile = File.createTempFile("titancode_worker_test_", ".mjs")
    try {
      val answersJson = JSONArray(stdinAnswers).toString()
      driverFile.writeText(
        """
        const payload = $payloadJson;
        const answers = $answersJson;
        let answerIdx = 0;

        // Wire self === globalThis just like DedicatedWorkerGlobalScope
        globalThis.self = globalThis;
        const __listeners = new Map();
        globalThis.addEventListener = (type, fn) => {
          if (!__listeners.has(type)) __listeners.set(type, []);
          __listeners.get(type).push(fn);
        };
        globalThis.removeEventListener = (type, fn) => {
          const arr = __listeners.get(type) || [];
          __listeners.set(type, arr.filter(f => f !== fn));
        };
        process.on("unhandledRejection", (reason) => {
          const ev = { reason, preventDefault() {} };
          for (const fn of (__listeners.get("unhandledrejection") || [])) fn(ev);
        });
        process.on("uncaughtException", (err) => {
          const ev = { error: err, message: err?.message || String(err), preventDefault() {} };
          for (const fn of (__listeners.get("error") || [])) fn(ev);
        });

        const events = [];
        const tStart = Date.now();

        globalThis.postMessage = (msg) => {
          if (msg.type === "prompt") {
            const reply = answerIdx < answers.length ? answers[answerIdx++] : "";
            setTimeout(() => {
              if (typeof globalThis.onmessage === "function") {
                globalThis.onmessage({ data: { type: "stdin_reply", id: msg.id, value: reply } });
              }
            }, 25);
          } else if (msg.type === "log") {
            events.push({ type: "log", level: msg.level, message: msg.message, isInternal: Boolean(msg.isInternal), t: Date.now() - tStart });
          } else if (msg.type === "done") {
            const out = { exitCode: msg.exitCode, elapsedMs: Date.now() - tStart, events };
            process.stdout.write("__TITAN_RESULT__" + JSON.stringify(out) + "\n");
            process.exit(0);
          }
        };

        $workerFnSrc

        workerEntry();
        globalThis.onmessage({ data: { type: "init", payload } });
        """.trimIndent()
      )

      val proc = ProcessBuilder("node", driverFile.absolutePath)
        .redirectErrorStream(true)
        .start()
      val finished = proc.waitFor(timeoutSeconds, TimeUnit.SECONDS)
      if (!finished) {
        proc.destroyForcibly()
        return HarnessResult(exitCode = -1, logs = emptyList(), elapsedMs = timeoutSeconds * 1000, timedOut = true)
      }
      val output = proc.inputStream.bufferedReader().readText()
      val markerLine = output.lines().lastOrNull { it.startsWith("__TITAN_RESULT__") }
        ?: throw AssertionError("No result marker in Node output (exit=${proc.exitValue()}):\n$output")
      val json = JSONObject(markerLine.removePrefix("__TITAN_RESULT__"))
      val logsArr = json.getJSONArray("events")
      val logs = (0 until logsArr.length()).map { i ->
        val o = logsArr.getJSONObject(i)
        Triple(o.getString("level"), o.getString("message"), o.getBoolean("isInternal"))
      }
      return HarnessResult(
        exitCode = json.getInt("exitCode"),
        logs = logs,
        elapsedMs = json.getLong("elapsedMs"),
      )
    } finally {
      driverFile.delete()
    }
  }

  @Test
  fun `acceptance 1 readline question then await fetch api github waits for response before exit 0`() {
    val script = """
      const readline = require("readline");
      const rl = readline.createInterface({ input: process.stdin, output: process.stdout });
      const user = await rl.question("Username: ");
      console.log("Fetching transactions...");
      const res = await fetch("https://api.github.com", { headers: { "User-Agent": "TitanCode-Test" } });
      console.log("Response status:", res.status, "for", user);
    """.trimIndent()

    val result = runWorkerInNode("first.mjs", script, stdinAnswers = listOf("octocat"))
    assertFalse("Timed out waiting for fetch", result.timedOut)
    assertEquals(0, result.exitCode)
    val msgs = result.logs.map { it.second }
    assertTrue("Expected Fetching log, got: $msgs", msgs.any { it.contains("Fetching transactions...") })
    assertTrue("Expected GitHub HTTP status printed after fetch, got: $msgs", msgs.any { it.contains("Response status: 200 for octocat") })
  }

  @Test
  fun `acceptance 2 unawaited main function with readline and fetch still waits and exits 0`() {
    val script = """
      const readline = require("readline");
      async function main() {
        const rl = readline.createInterface({ input: process.stdin, output: process.stdout });
        const user = await rl.question("Username: ");
        console.log("Fetching transactions...");
        const res = await fetch("https://api.github.com", { headers: { "User-Agent": "TitanCode-Test" } });
        console.log("Main done status:", res.status, user);
      }
      main();
    """.trimIndent()

    val result = runWorkerInNode("main_unawaited.mjs", script, stdinAnswers = listOf("titan"))
    assertFalse("Timed out waiting for unawaited main()", result.timedOut)
    assertEquals(0, result.exitCode)
    val msgs = result.logs.map { it.second }
    assertTrue("Expected Fetching log, got: $msgs", msgs.any { it.contains("Fetching transactions...") })
    assertTrue("Expected Main done status after fetch, got: $msgs", msgs.any { it.contains("Main done status: 200 titan") })
  }

  @Test
  fun `acceptance 3 setTimeout 3000ms waits full 3 seconds prints and then exits 0`() {
    val script = """
      console.log("Timer armed");
      setTimeout(() => {
        console.log("Timer fired after 3s");
      }, 3000);
    """.trimIndent()

    val result = runWorkerInNode("timer_test.js", script, timeoutSeconds = 12)
    assertFalse("Timed out waiting for 3s timer", result.timedOut)
    assertEquals(0, result.exitCode)
    assertTrue("Exited too early (${result.elapsedMs}ms < 2900ms)", result.elapsedMs >= 2900)
    val msgs = result.logs.map { it.second }
    assertTrue("Expected timer output before exit, got: $msgs", msgs.any { it.contains("Timer fired after 3s") })
  }

  @Test
  fun `acceptance 4 invalid url fetch prints Error message and exits with code 1`() {
    val awaitedScript = """
      const res = await fetch("http://nonexistent.invalid.titancode.example/test");
      console.log("Should not reach", res.status);
    """.trimIndent()
    val resAwaited = runWorkerInNode("bad_fetch.mjs", awaitedScript)
    assertEquals(1, resAwaited.exitCode)
    assertTrue(
      "Expected ERROR log containing 'Error: ', got: ${resAwaited.logs}",
      resAwaited.logs.any { it.first == "ERROR" && it.second.contains("Error: ") && !it.third }
    )

    val unawaitedScript = """
      async function main() {
        const res = await fetch("://malformed-url");
        console.log("Should not reach", res.status);
      }
      main();
    """.trimIndent()
    val resUnawaited = runWorkerInNode("bad_fetch_unawaited.mjs", unawaitedScript)
    assertEquals(1, resUnawaited.exitCode)
    assertTrue(
      "Expected ERROR log from unhandledrejection containing 'Error: ', got: ${resUnawaited.logs}",
      resUnawaited.logs.any { it.first == "ERROR" && it.second.contains("Error: ") && !it.third }
    )
  }

  @Test
  fun `acceptance 5 stop kills running script immediately with exit code 130`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val runner = NodeRunner(context)
    val events = mutableListOf<RunnerEvent>()

    runner.start(
      entryFile = "infinite.js",
      code = "setInterval(() => console.log('tick'), 1000);",
      virtualFiles = emptyMap(),
      envVars = emptyMap(),
      timeoutSec = 60,
      onEvent = { events.add(it) },
    )
    shadowOf(android.os.Looper.getMainLooper()).idle()

    runner.stop(emitStopped = true) { events.add(it) }
    shadowOf(android.os.Looper.getMainLooper()).idle()

    assertTrue(
      "Expected stop warning log, got: $events",
      events.any { it is RunnerEvent.Log && it.level == "WARN" && it.message.contains("Stop") }
    )
    assertTrue(
      "Expected Finished(130) on stop, got: $events",
      events.any { it == RunnerEvent.Finished(130) }
    )
  }

  @Test
  fun `event loop waits for async fs promises and open readline line listeners until close`() {
    val fsScript = """
      const fs = require("fs");
      async function run() {
        await fs.promises.writeFile("data.txt", "hello-async");
        const text = await fs.promises.readFile("data.txt", "utf8");
        console.log("FS:", text);
      }
      run();
    """.trimIndent()
    val fsRes = runWorkerInNode("fs_async.js", fsScript)
    assertEquals(0, fsRes.exitCode)
    assertTrue(fsRes.logs.any { it.second.contains("FS: hello-async") })

    val rlScript = """
      const readline = require("readline");
      const rl = readline.createInterface({ input: process.stdin, output: process.stdout });
      rl.on("line", (line) => {
        console.log("LINE:", line);
        if (line === "quit") rl.close();
      });
      rl.prompt();
    """.trimIndent()
    val rlRes = runWorkerInNode("rl_loop.js", rlScript, stdinAnswers = listOf("quit"))
    assertEquals(0, rlRes.exitCode)
    assertTrue(rlRes.logs.any { it.second.contains("LINE: quit") })
  }
}
