package com.example.run

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject

sealed interface RunnerEvent {
  data class Log(
    val level: String,
    val message: String,
    val stack: String? = null,
    val isInternalError: Boolean = false,
  ) : RunnerEvent

  data class WaitingForStdin(val requestId: String, val prompt: String) : RunnerEvent
  data class StdinCleared(val requestId: String) : RunnerEvent
  data class FsWrite(val path: String, val content: String) : RunnerEvent
  data class FsMkdir(val path: String) : RunnerEvent
  data class FsDelete(val path: String) : RunnerEvent
  data class Finished(val exitCode: Int) : RunnerEvent
}

/**
 * Node-compatible JavaScript / ESM / CommonJS / TypeScript sandboxed runner executing inside an
 * isolated WebView + Web Worker with virtual FS, readline stdin bridge, Node built-in shims,
 * user vs internal error attribution, timeout enforcement, and immediate cancellation (Stop).
 */
class NodeRunner(private val context: Context) {

  private val mainHandler = Handler(Looper.getMainLooper())
  private var activeWebView: WebView? = null
  private var timeoutRunnable: Runnable? = null
  private var isRunning = false
  private var runGeneration = 0L

  @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
  fun start(
    entryFile: String,
    code: String,
    virtualFiles: Map<String, String>,
    envVars: Map<String, String>,
    argv: List<String> = emptyList(),
    timeoutSec: Int = 30,
    stripTypeScript: Boolean = false,
    onEvent: (RunnerEvent) -> Unit,
  ) {
    val gen = ++runGeneration
    isRunning = true

    mainHandler.post {
      if (gen != runGeneration || !isRunning) return@post
      cleanupWebViewOnly(preserveRunning = true)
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
        fun onPromptStdin(requestId: String, prompt: String) {
          onEvent(RunnerEvent.WaitingForStdin(requestId, prompt))
        }

        @JavascriptInterface
        fun onFsWrite(path: String, content: String) {
          onEvent(RunnerEvent.FsWrite(path, content))
        }

        @JavascriptInterface
        fun onFsMkdir(path: String) {
          onEvent(RunnerEvent.FsMkdir(path))
        }

        @JavascriptInterface
        fun onFsDelete(path: String) {
          onEvent(RunnerEvent.FsDelete(path))
        }

        @JavascriptInterface
        fun onDone(exitCode: Int) {
          mainHandler.post {
            if (isRunning && activeWebView === webView && gen == runGeneration) {
              cleanupWebViewOnly()
              onEvent(RunnerEvent.Finished(exitCode))
            }
          }
        }
      }

      webView.addJavascriptInterface(bridge, "TitanRunnerBridge")

      val timeoutMs = (timeoutSec.coerceIn(5, 300) * 1000L)
      val tRunnable = Runnable {
        if (isRunning && activeWebView === webView && gen == runGeneration) {
          onEvent(
            RunnerEvent.Log(
              level = "ERROR",
              message = "[user code] Execution timed out after ${timeoutSec}s. Tap Stop or increase timeout in Settings.",
              isInternalError = false,
            )
          )
          cleanupWebViewOnly()
          onEvent(RunnerEvent.Finished(124))
        }
      }
      timeoutRunnable = tRunnable
      mainHandler.postDelayed(tRunnable, timeoutMs)

      val payloadJson = JSONObject().apply {
        put("entryFile", entryFile)
        put("code", code)
        put("files", JSONObject(virtualFiles))
        put("env", JSONObject(envVars))
        put("argv", JSONArray(listOf("node", entryFile) + argv))
        put("stripTs", stripTypeScript)
      }.toString()

      val html = buildHostHtml(payloadJson)
      webView.loadDataWithBaseURL("https://titancode.local/", html, "text/html", "utf-8", null)
    }
  }

  fun provideStdin(requestId: String, line: String) {
    mainHandler.post {
      val escapedId = JSONObject.quote(requestId)
      val escapedLine = JSONObject.quote(line)
      activeWebView?.evaluateJavascript("window.__deliverStdin && window.__deliverStdin($escapedId, $escapedLine);", null)
    }
  }

  fun stop(emitStopped: Boolean = true, onEvent: ((RunnerEvent) -> Unit)? = null) {
    val wasRunning = isRunning
    runGeneration++
    isRunning = false
    mainHandler.post {
      if (wasRunning || activeWebView != null) {
        cleanupWebViewOnly()
        if (emitStopped) {
          onEvent?.invoke(RunnerEvent.Log("WARN", "[user code] Process terminated by user (Stop)."))
          onEvent?.invoke(RunnerEvent.Finished(130))
        }
      }
    }
  }

  private fun cleanupWebViewOnly(preserveRunning: Boolean = false) {
    if (!preserveRunning) {
      isRunning = false
    }
    timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
    timeoutRunnable = null
    activeWebView?.let { wv ->
      runCatching { wv.evaluateJavascript("window.__terminateWorker && window.__terminateWorker();", null) }
      runCatching { wv.stopLoading() }
      runCatching { wv.destroy() }
    }
    activeWebView = null
  }

  internal fun buildHostHtml(payloadJson: String): String {
    val safePayload = payloadJson.replace("</", "<\\/")
    return """
<!DOCTYPE html>
<html>
<head><meta charset="utf-8" /></head>
<body>
<script>
(function() {
  const initialPayload = $safePayload;

  function workerEntry() {
    "use strict";

    let __activePayload = null;
    let __vfs = {};
    const __dirs = new Set(["", "."]);
    let __entryRunning = false;
    let __exited = false;
    let __exitCheckTimer = null;
    const __stdinWaiters = new Map();
    const __activeReadlines = new Set();
    const __activeFetches = new Set();
    const __activeXhrs = new Set();
    const __activeTimeouts = new Set();
    const __activeIntervals = new Set();
    const __activeImmediates = new Set();
    const __activeFsOps = new Set();
    let __stdinSeq = 1;

    const __origSetTimeout = self.setTimeout.bind(self);
    const __origClearTimeout = self.clearTimeout.bind(self);
    const __origSetInterval = self.setInterval.bind(self);
    const __origClearInterval = self.clearInterval.bind(self);
    const __origFetch = typeof self.fetch === "function" ? self.fetch.bind(self) : null;
    const __origXHR = typeof self.XMLHttpRequest === "function" ? self.XMLHttpRequest : null;

    function __normalizePath(p) {
      if (!p) return "";
      let s = String(p).replace(/\\/g, "/");
      if (s.startsWith("/workspace/")) s = s.slice("/workspace/".length);
      else if (s === "/workspace") s = "";
      else if (s.startsWith("/")) s = s.slice(1);
      const out = [];
      for (const seg of s.split("/")) {
        if (!seg || seg === ".") continue;
        if (seg === "..") out.pop();
        else out.push(seg);
      }
      return out.join("/");
    }

    function __formatVal(v, seen = new Set()) {
      if (v === null) return "null";
      if (v === undefined) return "undefined";
      if (typeof v === "bigint") return v.toString();
      if (typeof v === "string") return v;
      if (typeof v === "number" || typeof v === "boolean" || typeof v === "symbol") return String(v);
      if (v instanceof Error) return v.stack || (v.name + ": " + v.message);
      if (typeof v === "function") return "[Function: " + (v.name || "anonymous") + "]";
      if (seen.has(v)) return "[Circular]";
      seen.add(v);
      try {
        if (Array.isArray(v)) return "[ " + v.map(x => __formatVal(x, seen)).join(", ") + " ]";
        const entries = Object.entries(v).map(([k, val]) => k + ": " + __formatVal(val, seen));
        return "{ " + entries.join(", ") + " }";
      } catch (_) {
        return String(v);
      }
    }

    function __rewriteStack(rawStack, entryFile) {
      if (!rawStack) return "";
      return String(rawStack)
        .split("\n")
        .map(line => line.replace(/(?:blob:[^\s)]+|<anonymous>|eval at [^\s)]+|https:\/\/titancode\.local\/[^\s)]*):(\d+):(\d+)/g, (_, ln, col) => {
          const adjLine = Math.max(1, Number(ln) - 2);
          return entryFile + ":" + adjLine + ":" + col;
        }))
        .join("\n");
    }

    function __extractLocation(rawStack, entryFile) {
      const rewritten = __rewriteStack(rawStack, entryFile);
      const m = rewritten.match(/([A-Za-z0-9_./-]+\.[A-Za-z0-9]+:\d+:\d+)/);
      return m ? m[1] : (entryFile + ":1:1");
    }

    function __formatErrorMessage(err) {
      if (err instanceof Error) {
        const name = err.name || "Error";
        const m = err.message || "";
        if (!m) return "Error: " + name;
        if (name === "Error") return "Error: " + m;
        return "Error: " + name + ": " + m;
      }
      const s = String(err || "Unknown error");
      return s.startsWith("Error:") ? s : ("Error: " + s);
    }

    function __reportUserError(userErr) {
      const entryFile = (__activePayload && __activePayload.entryFile) || "script.js";
      const rawStack = userErr && userErr.stack ? userErr.stack : String(userErr);
      const loc = __extractLocation(rawStack, entryFile);
      const stack = __rewriteStack(rawStack, entryFile);
      const formatted = __formatErrorMessage(userErr);
      __emitLog("ERROR", ["[user code] " + loc + " -> " + formatted], stack, false);
    }

    function __emitLog(level, args, stack, isInternal) {
      const msg = args.map(a => __formatVal(a)).join(" ");
      self.postMessage({
        type: "log",
        level: level,
        message: msg,
        stack: stack || "",
        isInternal: Boolean(isInternal),
      });
    }

    function __hasPendingWork() {
      return __entryRunning
        || __stdinWaiters.size > 0
        || __activeReadlines.size > 0
        || __activeFetches.size > 0
        || __activeXhrs.size > 0
        || __activeTimeouts.size > 0
        || __activeIntervals.size > 0
        || __activeImmediates.size > 0
        || __activeFsOps.size > 0;
    }

    function __scheduleExitCheck() {
      if (__exited) return;
      if (__exitCheckTimer !== null) {
        __origClearTimeout(__exitCheckTimer);
        __exitCheckTimer = null;
      }
      if (__hasPendingWork()) return;
      __exitCheckTimer = __origSetTimeout(() => {
        __exitCheckTimer = null;
        if (__exited || __hasPendingWork()) return;
        Promise.resolve().then(() => {
          if (__exited || __hasPendingWork()) return;
          __exitCheckTimer = __origSetTimeout(() => {
            __exitCheckTimer = null;
            if (!__exited && !__hasPendingWork()) {
              __exit(0);
            }
          }, 15);
        });
      }, 15);
    }

    function __exit(code) {
      if (__exited) return;
      __exited = true;
      if (__exitCheckTimer !== null) {
        __origClearTimeout(__exitCheckTimer);
        __exitCheckTimer = null;
      }
      for (const id of __activeTimeouts) __origClearTimeout(id);
      for (const id of __activeIntervals) __origClearInterval(id);
      for (const id of __activeImmediates) __origClearTimeout(id);
      __activeTimeouts.clear();
      __activeIntervals.clear();
      __activeImmediates.clear();
      __stdinWaiters.clear();
      __activeReadlines.clear();
      self.postMessage({ type: "done", exitCode: Number(code) || 0 });
    }

    function __askStdin(promptText) {
      return new Promise((resolve) => {
        const id = "stdin_" + (__stdinSeq++);
        __stdinWaiters.set(id, (line) => {
          __stdinWaiters.delete(id);
          resolve(line);
          __scheduleExitCheck();
        });
        self.postMessage({ type: "prompt", id: id, prompt: String(promptText || "") });
      });
    }

    function __runWithPayload(payload) {
      try {
        __activePayload = payload || {};
        __vfs = Object.assign({}, __activePayload.files || {});
        for (const p of Object.keys(__vfs)) {
          const parts = p.split("/");
          let acc = "";
          for (let i = 0; i < parts.length - 1; i++) {
            acc = acc ? acc + "/" + parts[i] : parts[i];
            __dirs.add(acc);
          }
        }

        const console = {
          log: (...a) => __emitLog("INFO", a, "", false),
          info: (...a) => __emitLog("INFO", a, "", false),
          warn: (...a) => __emitLog("WARN", a, "", false),
          error: (...a) => {
            const err = a.find(x => x instanceof Error);
            const st = err ? __rewriteStack(err.stack, __activePayload.entryFile) : "";
            __emitLog("ERROR", a, st, false);
          },
          dir: (obj) => __emitLog("INFO", [__formatVal(obj)], "", false),
          table: (data) => {
            if (Array.isArray(data)) {
              __emitLog("INFO", [data.map((row, idx) => idx + " | " + __formatVal(row)).join("\n")], "", false);
            } else {
              __emitLog("INFO", [__formatVal(data)], "", false);
            }
          },
        };

        class EventEmitter {
          constructor() { this._ev = new Map(); }
          on(e, fn) { if (!this._ev.has(e)) this._ev.set(e, []); this._ev.get(e).push(fn); return this; }
          addListener(e, fn) { return this.on(e, fn); }
          once(e, fn) {
            const w = (...a) => { this.off(e, w); fn(...a); };
            return this.on(e, w);
          }
          off(e, fn) {
            const list = this._ev.get(e);
            if (list) this._ev.set(e, list.filter(f => f !== fn));
            return this;
          }
          removeListener(e, fn) { return this.off(e, fn); }
          emit(e, ...a) {
            const list = this._ev.get(e) || [];
            for (const fn of [...list]) fn(...a);
            return list.length > 0;
          }
        }

        class BufferShim extends Uint8Array {
          static from(val, enc = "utf8") {
            if (typeof val === "string") {
              if (enc === "base64") {
                const bin = atob(val);
                const arr = new BufferShim(bin.length);
                for (let i = 0; i < bin.length; i++) arr[i] = bin.charCodeAt(i);
                return arr;
              }
              if (enc === "hex") {
                const arr = new BufferShim(val.length / 2);
                for (let i = 0; i < arr.length; i++) arr[i] = parseInt(val.substr(i * 2, 2), 16);
                return arr;
              }
              return new BufferShim(new TextEncoder().encode(val));
            }
            return new BufferShim(val);
          }
          static alloc(size, fill = 0) {
            const b = new BufferShim(size);
            b.fill(fill);
            return b;
          }
          static isBuffer(obj) { return obj instanceof Uint8Array; }
          static concat(list) {
            const total = list.reduce((s, a) => s + a.length, 0);
            const out = new BufferShim(total);
            let offset = 0;
            for (const a of list) { out.set(a, offset); offset += a.length; }
            return out;
          }
          toString(enc = "utf8") {
            if (enc === "hex") return Array.from(this).map(b => b.toString(16).padStart(2, "0")).join("");
            if (enc === "base64") {
              let s = "";
              for (const b of this) s += String.fromCharCode(b);
              return btoa(s);
            }
            return new TextDecoder().decode(this);
          }
        }

        const pathShim = {
          sep: "/",
          delimiter: ":",
          join: (...parts) => parts.filter(Boolean).join("/").replace(/\/+/g, "/"),
          resolve: (...parts) => "/" + __normalizePath(parts.join("/")),
          dirname: (p) => { const n = __normalizePath(p); const i = n.lastIndexOf("/"); return i <= 0 ? "." : n.slice(0, i); },
          basename: (p, ext) => {
            const b = String(p).split("/").pop() || "";
            return ext && b.endsWith(ext) ? b.slice(0, -ext.length) : b;
          },
          extname: (p) => {
            const b = String(p).split("/").pop() || "";
            const i = b.lastIndexOf(".");
            return i > 0 ? b.slice(i) : "";
          },
          normalize: (p) => __normalizePath(p) || ".",
          isAbsolute: (p) => String(p).startsWith("/"),
        };
        pathShim.posix = pathShim;

        const fsShim = {
          existsSync: (p) => {
            const n = __normalizePath(p);
            return (n in __vfs) || __dirs.has(n);
          },
          readFileSync: (p, opts) => {
            const n = __normalizePath(p);
            if (!(n in __vfs)) throw new Error("ENOENT: no such file or directory, open '" + p + "'");
            const content = __vfs[n];
            if (opts === "utf8" || opts === "utf-8" || (opts && opts.encoding)) return content;
            return BufferShim.from(content, "utf8");
          },
          writeFileSync: (p, data) => {
            const n = __normalizePath(p);
            const text = typeof data === "string" ? data : String(data);
            __vfs[n] = text;
            self.postMessage({ type: "fs_write", path: n, content: text });
          },
          appendFileSync: (p, data) => {
            const n = __normalizePath(p);
            const prev = __vfs[n] || "";
            const text = prev + (typeof data === "string" ? data : String(data));
            __vfs[n] = text;
            self.postMessage({ type: "fs_write", path: n, content: text });
          },
          mkdirSync: (p) => {
            const n = __normalizePath(p);
            __dirs.add(n);
            self.postMessage({ type: "fs_mkdir", path: n });
          },
          readdirSync: (p) => {
            const dir = __normalizePath(p || ".");
            const prefix = dir ? dir + "/" : "";
            const out = new Set();
            for (const k of Object.keys(__vfs)) {
              if (k.startsWith(prefix)) {
                out.add(k.slice(prefix.length).split("/")[0]);
              }
            }
            return Array.from(out);
          },
          unlinkSync: (p) => {
            const n = __normalizePath(p);
            delete __vfs[n];
            self.postMessage({ type: "fs_delete", path: n });
          },
          statSync: (p) => {
            const n = __normalizePath(p);
            const isFile = n in __vfs;
            const isDir = __dirs.has(n);
            if (!isFile && !isDir) throw new Error("ENOENT: no such file '" + p + "'");
            return {
              isFile: () => isFile,
              isDirectory: () => isDir,
              size: isFile ? __vfs[n].length : 0,
            };
          },
          readFile: (p, opts, cb) => {
            if (typeof opts === "function") { cb = opts; opts = "utf8"; }
            const token = Symbol("fs_readFile");
            __activeFsOps.add(token);
            __origSetTimeout(() => {
              let val, err = null;
              try { val = fsShim.readFileSync(p, opts); } catch (e) { err = e; }
              __activeFsOps.delete(token);
              try {
                if (cb) cb(err, val);
                else if (err) throw err;
              } catch (cbErr) {
                __reportUserError(cbErr);
                __exit(1);
                return;
              } finally {
                __scheduleExitCheck();
              }
            }, 0);
          },
          writeFile: (p, d, cb) => {
            const token = Symbol("fs_writeFile");
            __activeFsOps.add(token);
            __origSetTimeout(() => {
              let err = null;
              try { fsShim.writeFileSync(p, d); } catch (e) { err = e; }
              __activeFsOps.delete(token);
              try {
                if (cb) cb(err);
                else if (err) throw err;
              } catch (cbErr) {
                __reportUserError(cbErr);
                __exit(1);
                return;
              } finally {
                __scheduleExitCheck();
              }
            }, 0);
          },
          appendFile: (p, d, cb) => {
            const token = Symbol("fs_appendFile");
            __activeFsOps.add(token);
            __origSetTimeout(() => {
              let err = null;
              try { fsShim.appendFileSync(p, d); } catch (e) { err = e; }
              __activeFsOps.delete(token);
              try {
                if (cb) cb(err);
                else if (err) throw err;
              } catch (cbErr) {
                __reportUserError(cbErr);
                __exit(1);
                return;
              } finally {
                __scheduleExitCheck();
              }
            }, 0);
          },
          readdir: (p, cb) => {
            const token = Symbol("fs_readdir");
            __activeFsOps.add(token);
            __origSetTimeout(() => {
              let val, err = null;
              try { val = fsShim.readdirSync(p); } catch (e) { err = e; }
              __activeFsOps.delete(token);
              try {
                if (cb) cb(err, val);
                else if (err) throw err;
              } catch (cbErr) {
                __reportUserError(cbErr);
                __exit(1);
                return;
              } finally {
                __scheduleExitCheck();
              }
            }, 0);
          },
        };
        function __trackFsPromise(exec) {
          const token = Symbol("fs_promise");
          __activeFsOps.add(token);
          return new Promise((resolve, reject) => {
            __origSetTimeout(() => {
              let val, err = null;
              try { val = exec(); } catch (e) { err = e; }
              __activeFsOps.delete(token);
              if (err) reject(err);
              else resolve(val);
              __scheduleExitCheck();
            }, 0);
          });
        }
        const fsPromises = {
          readFile: (p, opts = "utf8") => __trackFsPromise(() => fsShim.readFileSync(p, opts)),
          writeFile: (p, d) => __trackFsPromise(() => fsShim.writeFileSync(p, d)),
          appendFile: (p, d) => __trackFsPromise(() => fsShim.appendFileSync(p, d)),
          readdir: (p) => __trackFsPromise(() => fsShim.readdirSync(p)),
          mkdir: (p) => __trackFsPromise(() => fsShim.mkdirSync(p)),
          unlink: (p) => __trackFsPromise(() => fsShim.unlinkSync(p)),
          stat: (p) => __trackFsPromise(() => fsShim.statSync(p)),
        };
        fsShim.promises = fsPromises;

        const readlineShim = {
          createInterface: () => {
            const emitter = new EventEmitter();
            let closed = false;
            const syncReadlineRef = () => {
              const hasLineListeners = !closed && (
                ((emitter._ev.get("line") || []).length > 0) ||
                ((emitter._ev.get("SIGINT") || []).length > 0)
              );
              if (hasLineListeners) __activeReadlines.add(emitter);
              else __activeReadlines.delete(emitter);
              __scheduleExitCheck();
            };
            const origOn = emitter.on.bind(emitter);
            const origOff = emitter.off.bind(emitter);
            emitter.on = (e, fn) => {
              origOn(e, fn);
              syncReadlineRef();
              return emitter;
            };
            emitter.off = (e, fn) => {
              origOff(e, fn);
              syncReadlineRef();
              return emitter;
            };
            emitter.removeAllListeners = (e) => {
              if (e) emitter._ev.delete(e);
              else emitter._ev.clear();
              syncReadlineRef();
              return emitter;
            };
            emitter.question = (promptText, cb) => {
              return __askStdin(promptText).then((answer) => {
                if (cb) cb(answer);
                return answer;
              });
            };
            emitter.prompt = () => {
              if (closed) return;
              __askStdin("> ").then((line) => {
                if (!closed) emitter.emit("line", line);
              });
            };
            emitter.close = () => {
              if (!closed) {
                closed = true;
                __activeReadlines.delete(emitter);
                emitter.emit("close");
                __scheduleExitCheck();
              }
            };
            return emitter;
          },
        };

        const osShim = {
          platform: () => "android",
          arch: () => "arm64",
          homedir: () => "/workspace",
          tmpdir: () => "/tmp",
          hostname: () => "titancode",
          EOL: "\n",
          cpus: () => [{ model: "Android Mobile CPU", speed: 2400 }],
        };

        const utilShim = {
          format: (fmt, ...args) => {
            let i = 0;
            const out = String(fmt).replace(/%[sdjfoO%]/g, (m) => {
              if (m === "%%") return "%";
              if (i >= args.length) return m;
              const v = args[i++];
              if (m === "%j") return JSON.stringify(v, (_, val) => typeof val === "bigint" ? val.toString() : val);
              return __formatVal(v);
            });
            return [out, ...args.slice(i).map(a => __formatVal(a))].join(" ");
          },
          inspect: (v) => __formatVal(v),
          promisify: (fn) => (...args) => new Promise((res, rej) => fn(...args, (e, v) => e ? rej(e) : res(v))),
          TextEncoder,
          TextDecoder,
        };

        const assertShim = Object.assign(
          (cond, msg) => { if (!cond) throw new Error(msg || "Assertion failed"); },
          {
            ok: (cond, msg) => { if (!cond) throw new Error(msg || "Assertion failed"); },
            strictEqual: (a, b, msg) => { if (a !== b) throw new Error(msg || ("Expected " + __formatVal(a) + " === " + __formatVal(b))); },
            notStrictEqual: (a, b, msg) => { if (a === b) throw new Error(msg || "Expected values to differ"); },
            deepStrictEqual: (a, b, msg) => { if (JSON.stringify(a) !== JSON.stringify(b)) throw new Error(msg || "Deep equality failed"); },
            throws: (fn, msg) => {
              let threw = false;
              try { fn(); } catch (_) { threw = true; }
              if (!threw) throw new Error(msg || "Expected function to throw");
            },
            fail: (msg) => { throw new Error(msg || "Assertion failed"); },
          }
        );

        function __sha256Sync(bytes) {
          const K = [
            0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
            0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
            0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
            0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
            0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
            0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
            0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
            0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2
          ];
          let H = [0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19];
          const bitLen = bytes.length * 8;
          const paddedLen = Math.ceil((bytes.length + 9) / 64) * 64;
          const buf = new Uint8Array(paddedLen);
          buf.set(bytes);
          buf[bytes.length] = 0x80;
          const view = new DataView(buf.buffer);
          view.setUint32(paddedLen - 4, bitLen >>> 0, false);
          view.setUint32(paddedLen - 8, Math.floor(bitLen / 4294967296), false);
          const w = new Uint32Array(64);
          const rotr = (x, n) => (x >>> n) | (x << (32 - n));
          for (let i = 0; i < paddedLen; i += 64) {
            for (let t = 0; t < 16; t++) w[t] = view.getUint32(i + t * 4, false);
            for (let t = 16; t < 64; t++) {
              const s0 = rotr(w[t-15], 7) ^ rotr(w[t-15], 18) ^ (w[t-15] >>> 3);
              const s1 = rotr(w[t-2], 17) ^ rotr(w[t-2], 19) ^ (w[t-2] >>> 10);
              w[t] = (w[t-16] + s0 + w[t-7] + s1) >>> 0;
            }
            let [a,b,c,d,e,f,g,h] = H;
            for (let t = 0; t < 64; t++) {
              const S1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
              const ch = (e & f) ^ ((~e) & g);
              const temp1 = (h + S1 + ch + K[t] + w[t]) >>> 0;
              const S0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
              const maj = (a & b) ^ (a & c) ^ (b & c);
              const temp2 = (S0 + maj) >>> 0;
              h = g; g = f; f = e; e = (d + temp1) >>> 0;
              d = c; c = b; b = a; a = (temp1 + temp2) >>> 0;
            }
            H = [(H[0]+a)>>>0,(H[1]+b)>>>0,(H[2]+c)>>>0,(H[3]+d)>>>0,(H[4]+e)>>>0,(H[5]+f)>>>0,(H[6]+g)>>>0,(H[7]+h)>>>0];
          }
          const out = new BufferShim(32);
          const outV = new DataView(out.buffer);
          for (let i = 0; i < 8; i++) outV.setUint32(i * 4, H[i], false);
          return out;
        }

        const cryptoShim = {
          randomBytes: (size) => {
            const buf = BufferShim.alloc(size);
            self.crypto.getRandomValues(buf);
            return buf;
          },
          randomUUID: () => self.crypto.randomUUID ? self.crypto.randomUUID() : "00000000-0000-4000-8000-000000000000",
          createHash: () => {
            const chunks = [];
            return {
              update(d) { chunks.push(typeof d === "string" ? BufferShim.from(d) : BufferShim.from(d)); return this; },
              digest(enc) {
                const hashed = __sha256Sync(BufferShim.concat(chunks));
                return enc ? hashed.toString(enc) : hashed;
              },
            };
          },
          webcrypto: self.crypto,
        };

        const processShim = {
          argv: __activePayload.argv || ["node", __activePayload.entryFile],
          env: Object.assign({}, __activePayload.env || {}),
          platform: "android",
          arch: "arm64",
          version: "v20.12.0-titancode",
          cwd: () => "/workspace",
          exit: (code = 0) => __exit(code),
          nextTick: (fn, ...args) => queueMicrotask(() => fn(...args)),
          hrtime: Object.assign(
            (prev) => {
              const ms = performance.now();
              const sec = Math.floor(ms / 1000);
              const ns = Math.floor((ms % 1000) * 1e6);
              return prev ? [sec - prev[0], ns - prev[1]] : [sec, ns];
            },
            { bigint: () => BigInt(Math.floor(performance.now() * 1e6)) }
          ),
          stdout: { write: (s) => __emitLog("INFO", [String(s).replace(/\n$/, "")], "", false) },
          stderr: { write: (s) => __emitLog("ERROR", [String(s).replace(/\n$/, "")], "", false) },
          stdin: Object.assign(new EventEmitter(), {
            readLine: () => __askStdin(""),
          }),
        };

        function __attachTimerRefControls(id, activeSet) {
          if (id && (typeof id === "object" || typeof id === "function") && typeof id.unref === "function") {
            const origUnref = id.unref.bind(id);
            const origRef = typeof id.ref === "function" ? id.ref.bind(id) : null;
            id.unref = function() {
              activeSet.delete(id);
              __scheduleExitCheck();
              return origUnref();
            };
            if (origRef) {
              id.ref = function() {
                if (!__exited) activeSet.add(id);
                return origRef();
              };
            }
          }
          return id;
        }

        function __wrappedSetTimeout(fn, delay, ...args) {
          if (__exited) return 0;
          let fired = false;
          let id = null;
          id = __origSetTimeout(() => {
            fired = true;
            __activeTimeouts.delete(id);
            if (__exited) return;
            try {
              if (typeof fn === "function") fn(...args);
            } catch (err) {
              __reportUserError(err);
              __exit(1);
              return;
            } finally {
              __scheduleExitCheck();
            }
          }, Number(delay) || 0);
          if (!fired && !__exited) {
            __activeTimeouts.add(id);
            __attachTimerRefControls(id, __activeTimeouts);
          }
          return id;
        }

        function __wrappedClearTimeout(id) {
          if (id != null) {
            __activeTimeouts.delete(id);
            __origClearTimeout(id);
          }
          __scheduleExitCheck();
        }

        function __wrappedSetInterval(fn, delay, ...args) {
          if (__exited) return 0;
          const id = __origSetInterval(() => {
            if (__exited) return;
            try {
              if (typeof fn === "function") fn(...args);
            } catch (err) {
              __activeIntervals.delete(id);
              __origClearInterval(id);
              __reportUserError(err);
              __exit(1);
            }
          }, Number(delay) || 0);
          if (!__exited) {
            __activeIntervals.add(id);
            __attachTimerRefControls(id, __activeIntervals);
          }
          return id;
        }

        function __wrappedClearInterval(id) {
          if (id != null) {
            __activeIntervals.delete(id);
            __origClearInterval(id);
          }
          __scheduleExitCheck();
        }

        function __wrappedSetImmediate(fn, ...args) {
          if (__exited) return 0;
          let fired = false;
          let id = null;
          id = __origSetTimeout(() => {
            fired = true;
            __activeImmediates.delete(id);
            if (__exited) return;
            try {
              if (typeof fn === "function") fn(...args);
            } catch (err) {
              __reportUserError(err);
              __exit(1);
              return;
            } finally {
              __scheduleExitCheck();
            }
          }, 0);
          if (!fired && !__exited) __activeImmediates.add(id);
          return id;
        }

        function __wrappedClearImmediate(id) {
          if (id != null) {
            __activeImmediates.delete(id);
            __origClearTimeout(id);
          }
          __scheduleExitCheck();
        }

        const __wrappedFetch = (input, init) => {
          if (!__origFetch) {
            return Promise.reject(new Error("fetch is not available in this environment"));
          }
          const token = Symbol("fetch");
          __activeFetches.add(token);
          let p;
          try {
            p = Promise.resolve(__origFetch(input, init));
          } catch (syncErr) {
            __activeFetches.delete(token);
            __scheduleExitCheck();
            return Promise.reject(syncErr);
          }
          return p.then(
            (res) => {
              __activeFetches.delete(token);
              __scheduleExitCheck();
              return res;
            },
            (err) => {
              __activeFetches.delete(token);
              __scheduleExitCheck();
              const msg = String(err && err.message ? err.message : err);
              if (msg === "Failed to fetch" || msg.includes("CORS")) {
                __emitLog("WARN", ["Browser sandbox blocked this request (CORS or offline). Run in Terminal with real Node or PTY server."], "", false);
              }
              throw err;
            }
          );
        };

        self.setTimeout = __wrappedSetTimeout;
        self.clearTimeout = __wrappedClearTimeout;
        self.setInterval = __wrappedSetInterval;
        self.clearInterval = __wrappedClearInterval;
        self.setImmediate = __wrappedSetImmediate;
        self.clearImmediate = __wrappedClearImmediate;
        self.fetch = __wrappedFetch;

        if (__origXHR) {
          self.XMLHttpRequest = class TrackedXMLHttpRequest extends __origXHR {
            send(...args) {
              const token = Symbol("xhr");
              let cleaned = false;
              const done = () => {
                if (cleaned) return;
                cleaned = true;
                __activeXhrs.delete(token);
                __scheduleExitCheck();
              };
              __activeXhrs.add(token);
              this.addEventListener("loadend", done, { once: true });
              this.addEventListener("error", done, { once: true });
              this.addEventListener("abort", done, { once: true });
              try {
                return super.send(...args);
              } catch (err) {
                done();
                throw err;
              }
            }
          };
        }

        const __builtins = {
          readline: readlineShim,
          "readline/promises": readlineShim,
          fs: fsShim,
          "fs/promises": fsPromises,
          path: pathShim,
          "path/posix": pathShim,
          os: osShim,
          util: utilShim,
          events: Object.assign(EventEmitter, { EventEmitter }),
          assert: assertShim,
          url: { URL, URLSearchParams, fileURLToPath: (u) => String(u).replace(/^file:\/\//, ""), pathToFileURL: (p) => new URL("file://" + p) },
          crypto: cryptoShim,
          buffer: { Buffer: BufferShim },
          timers: {
            setTimeout: __wrappedSetTimeout,
            clearTimeout: __wrappedClearTimeout,
            setInterval: __wrappedSetInterval,
            clearInterval: __wrappedClearInterval,
            setImmediate: __wrappedSetImmediate,
            clearImmediate: __wrappedClearImmediate,
          },
          "timers/promises": {
            setTimeout: (ms, val) => new Promise((res) => __wrappedSetTimeout(() => res(val), ms)),
            setImmediate: (val) => new Promise((res) => __wrappedSetImmediate(() => res(val))),
          },
          process: processShim,
        };

        const __moduleCache = new Map();

        function __stripBasicTs(src) {
          return String(src)
            .replace(/^\s*(?:export\s+)?interface\s+[A-Za-z_$][A-Za-z0-9_$]*[\s\S]*?\n\}/gm, "")
            .replace(/^\s*(?:export\s+)?type\s+[A-Za-z_$][A-Za-z0-9_$]*\s*=[^;]+;?/gm, "")
            .replace(/(:\s*(?:string|number|boolean|any|void|unknown|never|bigint|object)(?:\[\])?)(?=[,)=;\n])/g, "")
            .replace(/\s+as\s+[A-Za-z_$][A-Za-z0-9_$<>[\]| ]*/g, "");
        }

        function __transformEsmToCjs(src) {
          let out = __activePayload.stripTs ? __stripBasicTs(src) : src;
          out = out.replace(/^\s*import\s+\*\s+as\s+([A-Za-z_$][A-Za-z0-9_$]*)\s+from\s+["']([^"']+)["']\s*;?/gm, 'const $1 = __titanRequire("$2");');
          out = out.replace(/^\s*import\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*,\s*\{([^}]+)\}\s+from\s+["']([^"']+)["']\s*;?/gm, (_, def, named, mod) => {
            const n = named.replace(/\s+as\s+/g, ": ");
            return 'const ' + def + ' = (__titanRequire("' + mod + '").default ?? __titanRequire("' + mod + '")); const {' + n + '} = __titanRequire("' + mod + '");';
          });
          out = out.replace(/^\s*import\s+\{([^}]+)\}\s+from\s+["']([^"']+)["']\s*;?/gm, (_, named, mod) => {
            const n = named.replace(/\s+as\s+/g, ": ");
            return 'const {' + n + '} = __titanRequire("' + mod + '");';
          });
          out = out.replace(/^\s*import\s+([A-Za-z_$][A-Za-z0-9_$]*)\s+from\s+["']([^"']+)["']\s*;?/gm, 'const $1 = (__titanRequire("$2").default ?? __titanRequire("$2"));');
          out = out.replace(/^\s*import\s+["']([^"']+)["']\s*;?/gm, '__titanRequire("$1");');
          out = out.replace(/^\s*export\s+default\s+/gm, 'module.exports.default = ');
          out = out.replace(/^\s*export\s+(async\s+)?function\s+([A-Za-z_$][A-Za-z0-9_$]*)/gm, '$1function $2');
          out = out.replace(/^\s*export\s+(const|let|var)\s+/gm, '$1 ');
          out = out.replace(/^\s*export\s+\{[^}]+\}\s*;?/gm, '');
          return out;
        }

        function __titanRequire(specifier, fromFile = __activePayload.entryFile) {
          const clean = String(specifier).replace(/^node:/, "");
          if (clean in __builtins) {
            const b = __builtins[clean];
            return Object.assign({ default: b }, b);
          }
          if (clean.startsWith("./") || clean.startsWith("../") || clean.startsWith("/")) {
            const baseDir = pathShim.dirname(fromFile);
            let rel = __normalizePath(baseDir === "." ? clean : baseDir + "/" + clean);
            const candidates = [rel, rel + ".js", rel + ".mjs", rel + ".cjs", rel + ".ts", rel + ".json", rel + "/index.js"];
            const found = candidates.find(c => c in __vfs);
            if (!found) {
              throw new Error("Cannot find module '" + specifier + "' from '" + fromFile + "'");
            }
            if (__moduleCache.has(found)) return __moduleCache.get(found).exports;
            const mod = { exports: {} };
            __moduleCache.set(found, mod);
            if (found.endsWith(".json")) {
              mod.exports = JSON.parse(__vfs[found]);
              return mod.exports;
            }
            const transformed = __transformEsmToCjs(__vfs[found]);
            const fn = new Function(
              "exports", "require", "module", "__filename", "__dirname", "process", "Buffer", "console",
              "setTimeout", "clearTimeout", "setInterval", "clearInterval", "setImmediate", "clearImmediate", "fetch",
              transformed
            );
            fn(
              mod.exports, (s) => __titanRequire(s, found), mod, "/" + found, "/" + pathShim.dirname(found), processShim, BufferShim, console,
              __wrappedSetTimeout, __wrappedClearTimeout, __wrappedSetInterval, __wrappedClearInterval, __wrappedSetImmediate, __wrappedClearImmediate, __wrappedFetch
            );
            return mod.exports;
          }
          throw new Error("Module '" + specifier + "' is not available in the in-app runner. Use Terminal (real Node) instead.");
        }

        self.addEventListener("unhandledrejection", (ev) => {
          if (__exited) return;
          if (ev && typeof ev.preventDefault === "function") ev.preventDefault();
          const reason = ev && "reason" in ev ? ev.reason : ev;
          __reportUserError(reason);
          __exit(1);
        });
        self.addEventListener("error", (ev) => {
          if (__exited) return;
          if (ev && typeof ev.preventDefault === "function") ev.preventDefault();
          const err = (ev && ev.error) || (ev && ev.message) || "Uncaught worker error";
          __reportUserError(err);
          __exit(1);
        });

        (async () => {
          __entryRunning = true;
          try {
            const transformed = __transformEsmToCjs(__activePayload.code || "");
            const AsyncFunction = Object.getPrototypeOf(async function(){}).constructor;
            const entryMod = { exports: {} };
            const fn = new AsyncFunction(
              "exports", "require", "module", "__filename", "__dirname", "process", "Buffer", "console", "global",
              "setTimeout", "clearTimeout", "setInterval", "clearInterval", "setImmediate", "clearImmediate", "fetch",
              transformed
            );
            await fn(
              entryMod.exports,
              (s) => __titanRequire(s, __activePayload.entryFile),
              entryMod,
              "/" + __activePayload.entryFile,
              "/" + pathShim.dirname(__activePayload.entryFile),
              processShim,
              BufferShim,
              console,
              self,
              __wrappedSetTimeout,
              __wrappedClearTimeout,
              __wrappedSetInterval,
              __wrappedClearInterval,
              __wrappedSetImmediate,
              __wrappedClearImmediate,
              __wrappedFetch
            );
            __entryRunning = false;
            __scheduleExitCheck();
          } catch (userErr) {
            __entryRunning = false;
            __reportUserError(userErr);
            __exit(1);
          }
        })();
      } catch (internalErr) {
        __emitLog("ERROR", ["[TitanCode internal] Runner bootstrap error: " + (internalErr && internalErr.message ? internalErr.message : String(internalErr))], internalErr && internalErr.stack ? String(internalErr.stack) : "", true);
        __exit(1);
      }
    }

    self.onmessage = (ev) => {
      const msg = ev.data || {};
      if (msg.type === "init") {
        __runWithPayload(msg.payload);
      } else if (msg.type === "stdin_reply") {
        const cb = __stdinWaiters.get(msg.id);
        if (cb) {
          __stdinWaiters.delete(msg.id);
          cb(msg.value);
        }
      }
    };
  }

  let worker = null;
  let workerUrl = null;
  try {
    const workerSource = "(" + workerEntry.toString() + ")();";
    const blob = new Blob([workerSource], { type: "application/javascript" });
    workerUrl = URL.createObjectURL(blob);
    worker = new Worker(workerUrl);

    worker.onmessage = function(ev) {
      const msg = ev.data || {};
      if (msg.type === "log") {
        TitanRunnerBridge.onLog(msg.level || "INFO", msg.message || "", msg.stack || "", Boolean(msg.isInternal));
      } else if (msg.type === "prompt") {
        TitanRunnerBridge.onPromptStdin(msg.id, msg.prompt || "");
      } else if (msg.type === "fs_write") {
        TitanRunnerBridge.onFsWrite(msg.path, msg.content);
      } else if (msg.type === "fs_mkdir") {
        TitanRunnerBridge.onFsMkdir(msg.path);
      } else if (msg.type === "fs_delete") {
        TitanRunnerBridge.onFsDelete(msg.path);
      } else if (msg.type === "done") {
        TitanRunnerBridge.onDone(msg.exitCode || 0);
      }
    };

    worker.onerror = function(err) {
      TitanRunnerBridge.onLog("ERROR", "[TitanCode internal] Worker error: " + (err.message || "unknown error"), "", true);
      TitanRunnerBridge.onDone(1);
    };

    worker.postMessage({ type: "init", payload: initialPayload });
  } catch (bootstrapErr) {
    TitanRunnerBridge.onLog("ERROR", "[TitanCode internal] Failed to spawn runner worker: " + (bootstrapErr && bootstrapErr.message ? bootstrapErr.message : String(bootstrapErr)), "", true);
    TitanRunnerBridge.onDone(1);
  }

  window.__deliverStdin = function(id, value) {
    if (worker) worker.postMessage({ type: "stdin_reply", id: id, value: value });
  };

  window.__terminateWorker = function() {
    try { if (worker) worker.terminate(); } catch (_) {}
    try { if (workerUrl) URL.revokeObjectURL(workerUrl); } catch (_) {}
  };
})();
</script>
</body>
</html>
""".trimIndent()
  }

  companion object {
    /**
     * Pure Kotlin helper mirroring the runner's ESM->CJS transform & path normalizer for JVM tests.
     */
    fun normalizeWorkspacePath(p: String): String {
      if (p.isBlank()) return ""
      val clean = p.replace('\\', '/')
        .removePrefix("/workspace/")
        .let { if (it == "/workspace") "" else it.trimStart('/') }
      val stack = ArrayDeque<String>()
      for (seg in clean.split('/')) {
        when (seg) {
          "", "." -> Unit
          ".." -> if (stack.isNotEmpty()) stack.removeLast()
          else -> stack.addLast(seg)
        }
      }
      return stack.joinToString("/")
    }
  }
}
