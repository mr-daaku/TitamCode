package com.example.run

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.example.fs.CodeLanguage
import org.json.JSONObject

class LanguagePackRunner(private val context: Context) {
  private val mainHandler = Handler(Looper.getMainLooper())
  private var activeWebView: WebView? = null
  private var timeoutRunnable: Runnable? = null

  @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
  fun runWithPack(
    filePath: String,
    code: String,
    language: CodeLanguage,
    packBundleJs: String,
    timeoutSec: Int = 30,
    onEvent: (RunnerEvent) -> Unit,
  ) {
    stop()
    mainHandler.post {
      val webView = WebView(context.applicationContext)
      activeWebView = webView
      webView.settings.javaScriptEnabled = true
      webView.settings.domStorageEnabled = true

      val bridge = object {
        @JavascriptInterface
        fun onLog(level: String, message: String, stack: String, isInternal: Boolean) {
          onEvent(RunnerEvent.Log(level, message, stack.takeIf { it.isNotBlank() }, isInternal))
        }

        @JavascriptInterface
        fun onDone(exitCode: Int) {
          mainHandler.post {
            if (activeWebView === webView) {
              cleanup()
              onEvent(RunnerEvent.Finished(exitCode))
            }
          }
        }
      }
      webView.addJavascriptInterface(bridge, "TitanPackBridge")

      val tRunnable = Runnable {
        if (activeWebView === webView) {
          onEvent(RunnerEvent.Log("ERROR", "[user code] Execution timed out after ${timeoutSec}s.", isInternalError = false))
          cleanup()
          onEvent(RunnerEvent.Finished(124))
        }
      }
      timeoutRunnable = tRunnable
      mainHandler.postDelayed(tRunnable, timeoutSec.coerceIn(5, 300) * 1000L)

      val html = buildPackHtml(language, code, filePath, packBundleJs)
      webView.loadDataWithBaseURL("https://titancode.local/", html, "text/html", "utf-8", null)
    }
  }

  fun stop() {
    mainHandler.post { cleanup() }
  }

  private fun cleanup() {
    timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
    timeoutRunnable = null
    activeWebView?.let { wv ->
      runCatching { wv.stopLoading() }
      runCatching { wv.destroy() }
    }
    activeWebView = null
  }

  private fun buildPackHtml(
    language: CodeLanguage,
    code: String,
    filePath: String,
    packBundleJs: String,
  ): String {
    val quotedCode = JSONObject.quote(code)
    val quotedFile = JSONObject.quote(filePath)
    val safeBundle = packBundleJs.replace("</", "<\\/")
    return """
<!DOCTYPE html>
<html>
<head><meta charset="utf-8" /></head>
<body>
<script>
$safeBundle
</script>
<script>
(async function() {
  const userCode = $quotedCode;
  const entryFile = $quotedFile;
  const emit = (lvl, msg, stack, internal) => TitanPackBridge.onLog(lvl, String(msg), String(stack || ""), Boolean(internal));
  try {
    const lang = "${language.name}";
    if (lang === "PYTHON" && typeof loadPyodide === "function") {
      const py = await loadPyodide({ stdout: (t) => emit("INFO", t), stderr: (t) => emit("ERROR", t) });
      await py.runPythonAsync(userCode);
      TitanPackBridge.onDone(0);
    } else if (lang === "SQL" && typeof initSqlJs === "function") {
      const SQL = await initSqlJs();
      const db = new SQL.Database();
      const res = db.exec(userCode);
      emit("INFO", JSON.stringify(res, null, 2));
      TitanPackBridge.onDone(0);
    } else {
      emit("WARN", "Runtime adapter for ${language.displayName} loaded (" + entryFile + "). Run via Remote PTY for full native CLI.", "", false);
      TitanPackBridge.onDone(0);
    }
  } catch (err) {
    emit("ERROR", "[user code] " + entryFile + ":1:1 -> " + (err && err.message ? err.message : err), err && err.stack ? err.stack : "", false);
    TitanPackBridge.onDone(1);
  }
})();
</script>
</body>
</html>
""".trimIndent()
  }
}
