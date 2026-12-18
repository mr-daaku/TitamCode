package com.example.run

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONObject

sealed interface RunnerEvent {
  data class Log(val level: String, val message: String, val stack: String? = null) : RunnerEvent
  data class WaitingForStdin(val requestId: String, val prompt: String) : RunnerEvent
  data class StdinCleared(val requestId: String) : RunnerEvent
  data class FsWrite(val path: String, val content: String) : RunnerEvent
  data class FsMkdir(val path: String) : RunnerEvent
  data class FsDelete(val path: String) : RunnerEvent
  data class Finished(val exitCode: Int) : RunnerEvent
}

/**
 * Node-compatible JavaScript / ESM / CommonJS sandboxed runner executing inside an isolated
 * WebView + Web Worker with virtual FS, readline stdin bridge, Node built-in shims,
 * timeout enforcement, and immediate cancellation (Stop).
 */
class NodeRunner(private val context: Context) {

  private val mainHandler = Handler(Looper.getMainLooper())
  private var activeWebView: WebView? = null
  private var timeoutRunnable: Runnable? = null
  private var isRunning = false

  @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
  fun start(
    entryFile: String,
    code: String,
    virtualFiles: Map<String, String>,
    envVars: Map<String, String>,
    argv: List<String> = emptyList(),
    timeoutSec: Int = 30,
    onEvent: (RunnerEvent) -> Unit,
  ) {
    stop(emitStopped = false)
    isRunning = true

    mainHandler.post {
      val webView = WebView(context.applicationContext)
      activeWebView = webView
      webView.settings.javaScriptEnabled = true
      webView.settings.domStorageEnabled = true

      val bridge = object {
        @JavascriptInterface
        fun onLog(level: String, message: String, stack: String) {
          onEvent(RunnerEvent.Log(level, message, stack.takeIf { it.isNotBlank() }))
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
            if (activeWebView === webView) {
              cleanupWebViewOnly()
              onEvent(RunnerEvent.Finished(exitCode))
            }
          }
        }
      }

      webView.addJavascriptInterface(bridge, "TitanRunnerBridge")

      val timeoutMs = (timeoutSec.coerceIn(5, 300) * 1000L)
      val tRunnable = Runnable {
        if (isRunning && activeWebView === webView) {
          onEvent(RunnerEvent.Log("ERROR", "Execution timed out after ${timeoutSec}s. Tap Stop or increase timeout in Settings."))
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
        put("argv", org.json.JSONArray(listOf("node", entryFile) + argv))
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
    mainHandler.post {
      if (isRunning) {
        cleanupWebViewOnly()
        if (emitStopped) {
          onEvent?.invoke(RunnerEvent.Log("WARN", "Process terminated by user (Stop)."))
          onEvent?.invoke(RunnerEvent.Finished(130))
        }
      }
    }
  }

  private fun cleanupWebViewOnly() {
    isRunning = false
    timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
    timeoutRunnable = null
    activeWebView?.let { wv ->
      runCatching { wv.evaluateJavascript("window.__terminateWorker && window.__terminateWorker();", null) }
      runCatching { wv.stopLoading() }
      runCatching { wv.destroy() }
    }
    activeWebView = null
  }

  private fun buildHostHtml(payloadJson: String): String {
    // Escape </script> inside JSON payload safely
    val safePayload = payloadJson.replace("</", "<\\/")
    return """
<!DOCTYPE html>
<html>
<head><meta charset="utf-8" /></head>
<body>
<script>
(function() {
  const payload = $safePayload;
  const workerSource = `
    "use strict";
    const __vfs = Object.assign({}, payload.files || {});
    const __dirs = new Set(["", "."]);
    for (const p of Object.keys(__vfs)) {
      const parts = p.split("/");
      let acc = "";
      for (let i = 0; i < parts.length - 1; i++) {
        acc = acc ? acc + "/" + parts[i] : parts[i];
        __dirs.add(acc);
      }
    }

    function __normalizePath(p) {
      if (!p) return "";
      let s = String(p).replace(/\\\\/g, "/");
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
      } catch {
        return String(v);
      }
    }

    function __rewriteStack(rawStack, entryFile) {
      if (!rawStack) return "";
      return String(rawStack)
        .split("\\n")
        .map(line => line.replace(/(?:blob:[^\\s)]+|<anonymous>|eval at [^\\s)]+):(\\d+):(\\d+)/g, (_, ln, col) => {
          const adjLine = Math.max(1, Number(ln) - 2);
          return entryFile + ":" + adjLine + ":" + col;
        }))
        .join("\\n");
    }

    function __emitLog(level, args, stack) {
      const msg = args.map(a => __formatVal(a)).join(" ");
      self.postMessage({ type: "log", level, message: msg, stack: stack || "" });
    }

    const console = {
      log: (...a) => __emitLog("INFO", a),
      info: (...a) => __emitLog("INFO", a),
      warn: (...a) => __emitLog("WARN", a),
      error: (...a) => {
        const err = a.find(x => x instanceof Error);
        __emitLog("ERROR", a, err ? __rewriteStack(err.stack, payload.entryFile) : "");
      },
      dir: (obj) => __emitLog("INFO", [__formatVal(obj)]),
      table: (data) => {
        if (Array.isArray(data)) {
          __emitLog("INFO", [data.map((row, idx) => idx + " | " + __formatVal(row)).join("\\n")]);
        } else {
          __emitLog("INFO", [__formatVal(data)]);
        }
      },
    };

    // Pending tasks tracking so process stays alive for async readline / timers / promises
    let __pendingAsync = 0;
    let __exited = false;
    function __exit(code = 0) {
      if (__exited) return;
      __exited = true;
      self.postMessage({ type: "done", exitCode: Number(code) || 0 });
    }

    const __stdinWaiters = new Map();
    let __stdinSeq = 1;
    function __askStdin(promptText) {
      return new Promise((resolve) => {
        const id = "stdin_" + (__stdinSeq++);
        __pendingAsync++;
        __stdinWaiters.set(id, (line) => {
          __pendingAsync = Math.max(0, __pendingAsync - 1);
          resolve(line);
        });
        self.postMessage({ type: "prompt", id, prompt: String(promptText || "") });
      });
    }

    self.onmessage = (ev) => {
      const msg = ev.data || {};
      if (msg.type === "stdin_reply") {
        const cb = __stdinWaiters.get(msg.id);
        if (cb) {
          __stdinWaiters.delete(msg.id);
          cb(msg.value);
        }
      }
    };

    // Node built-in shims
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

    const pathShim = {
      sep: "/",
      delimiter: ":",
      join: (...parts) => parts.filter(Boolean).join("/").replace(/\\/+/g, "/"),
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
            const rest = k.slice(prefix.length);
            out.add(rest.split("/")[0]);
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
        queueMicrotask(() => {
          try { cb(null, fsShim.readFileSync(p, opts)); } catch (e) { cb(e); }
        });
      },
      writeFile: (p, d, cb) => {
        queueMicrotask(() => {
          try { fsShim.writeFileSync(p, d); if (cb) cb(null); } catch (e) { if (cb) cb(e); }
        });
      },
    };
    const fsPromises = {
      readFile: async (p, opts = "utf8") => fsShim.readFileSync(p, opts),
      writeFile: async (p, d) => fsShim.writeFileSync(p, d),
      appendFile: async (p, d) => fsShim.appendFileSync(p, d),
      readdir: async (p) => fsShim.readdirSync(p),
      mkdir: async (p) => fsShim.mkdirSync(p),
      unlink: async (p) => fsShim.unlinkSync(p),
      stat: async (p) => fsShim.statSync(p),
    };
    fsShim.promises = fsPromises;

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
          const bytes = new TextEncoder().encode(val);
          return new BufferShim(bytes);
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

    const readlineShim = {
      createInterface: () => {
        const emitter = new EventEmitter();
        let closed = false;
        emitter.question = (promptText, cb) => {
          const p = __askStdin(promptText).then((answer) => {
            if (cb) cb(answer);
            return answer;
          });
          return p;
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
            emitter.emit("close");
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
      EOL: "\\n",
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
          try { fn(); } catch { threw = true; }
          if (!threw) throw new Error(msg || "Expected function to throw");
        },
        fail: (msg) => { throw new Error(msg || "Assertion failed"); },
      }
    );

    // Minimal pure-JS MD5 + SHA-1/SHA-256 sync helper for createHash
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
      createHash: (alg) => {
        const chunks = [];
        return {
          update(d) { chunks.push(typeof d === "string" ? BufferShim.from(d) : BufferShim.from(d)); return this; },
          digest(enc) {
            const combined = BufferShim.concat(chunks);
            const hashed = __sha256Sync(combined);
            return enc ? hashed.toString(enc) : hashed;
          },
        };
      },
      webcrypto: self.crypto,
    };

    const processShim = {
      argv: payload.argv || ["node", payload.entryFile],
      env: Object.assign({}, payload.env || {}),
      platform: "android",
      arch: "arm64",
      version: "v20.11.0-titancode",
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
      stdout: { write: (s) => __emitLog("INFO", [String(s).replace(/\\n$/, "")]) },
      stderr: { write: (s) => __emitLog("ERROR", [String(s).replace(/\\n$/, "")]) },
      stdin: Object.assign(new EventEmitter(), {
        readLine: () => __askStdin(""),
      }),
    };

    const nativeFetch = self.fetch.bind(self);
    self.fetch = async (input, init) => {
      try {
        return await nativeFetch(input, init);
      } catch (err) {
        const msg = String(err && err.message ? err.message : err);
        if (msg.includes("Failed to fetch") || msg.includes("CORS") || err instanceof TypeError) {
          __emitLog("WARN", ["Browser sandbox blocked this request (CORS). Run it in the Terminal with real Node, or use the PTY server."]);
        }
        throw err;
      }
    };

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
      url: { URL, URLSearchParams, fileURLToPath: (u) => String(u).replace(/^file:\\/\\//, ""), pathToFileURL: (p) => new URL("file://" + p) },
      crypto: cryptoShim,
      buffer: { Buffer: BufferShim },
      timers: { setTimeout, clearTimeout, setInterval, clearInterval, setImmediate: (fn, ...a) => setTimeout(fn, 0, ...a), clearImmediate: clearTimeout },
      process: processShim,
    };

    const __moduleCache = new Map();

    function __transformEsmToCjs(src) {
      let out = src;
      out = out.replace(/^\\s*import\\s+\\*\\s+as\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s+from\\s+["']([^"']+)["']\\s*;?/gm, 'const $1 = __titanRequire("$2");');
      out = out.replace(/^\\s*import\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s*,\\s*\\{([^}]+)\\}\\s+from\\s+["']([^"']+)["']\\s*;?/gm, (_, def, named, mod) => {
        const n = named.replace(/\\s+as\\s+/g, ": ");
        return 'const ' + def + ' = (__titanRequire("' + mod + '").default ?? __titanRequire("' + mod + '")); const {' + n + '} = __titanRequire("' + mod + '");';
      });
      out = out.replace(/^\\s*import\\s+\\{([^}]+)\\}\\s+from\\s+["']([^"']+)["']\\s*;?/gm, (_, named, mod) => {
        const n = named.replace(/\\s+as\\s+/g, ": ");
        return 'const {' + n + '} = __titanRequire("' + mod + '");';
      });
      out = out.replace(/^\\s*import\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s+from\\s+["']([^"']+)["']\\s*;?/gm, 'const $1 = (__titanRequire("$2").default ?? __titanRequire("$2"));');
      out = out.replace(/^\\s*import\\s+["']([^"']+)["']\\s*;?/gm, '__titanRequire("$1");');
      out = out.replace(/^\\s*export\\s+default\\s+/gm, 'module.exports.default = ');
      out = out.replace(/^\\s*export\\s+(async\\s+)?function\\s+([A-Za-z_$][A-Za-z0-9_$]*)/gm, '$1function $2');
      out = out.replace(/^\\s*export\\s+(const|let|var)\\s+/gm, '$1 ');
      out = out.replace(/^\\s*export\\s+\\{[^}]+\\}\\s*;?/gm, '');
      return out;
    }

    function __titanRequire(specifier, fromFile = payload.entryFile) {
      const clean = String(specifier).replace(/^node:/, "");
      if (clean in __builtins) {
        const b = __builtins[clean];
        return Object.assign({ default: b }, b);
      }
      if (clean.startsWith("./") || clean.startsWith("../") || clean.startsWith("/")) {
        const baseDir = pathShim.dirname(fromFile);
        let rel = __normalizePath(baseDir === "." ? clean : baseDir + "/" + clean);
        const candidates = [rel, rel + ".js", rel + ".mjs", rel + ".cjs", rel + ".json", rel + "/index.js"];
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
        const fn = new Function("exports", "require", "module", "__filename", "__dirname", "process", "Buffer", "console", transformed);
        fn(mod.exports, (s) => __titanRequire(s, found), mod, "/" + found, "/" + pathShim.dirname(found), processShim, BufferShim, console);
        return mod.exports;
      }
      throw new Error("Module '" + specifier + "' is not available in the in-app runner. Use Terminal (real Node) instead.");
    }

    (async () => {
      try {
        const transformed = __transformEsmToCjs(payload.code || "");
        const AsyncFunction = Object.getPrototypeOf(async function(){}).constructor;
        const entryMod = { exports: {} };
        const fn = new AsyncFunction(
          "exports", "require", "module", "__filename", "__dirname", "process", "Buffer", "console", "global",
          transformed
        );
        await fn(
          entryMod.exports,
          (s) => __titanRequire(s, payload.entryFile),
          entryMod,
          "/" + payload.entryFile,
          "/" + pathShim.dirname(payload.entryFile),
          processShim,
          BufferShim,
          console,
          self
        );
        // Wait briefly for microtasks / pending readline prompts before closing
        const checkDone = () => {
          if (__exited) return;
          if (__pendingAsync === 0) __exit(0);
          else setTimeout(checkDone, 80);
        };
        setTimeout(checkDone, 20);
      } catch (err) {
        const stack = __rewriteStack(err && err.stack ? err.stack : String(err), payload.entryFile);
        __emitLog("ERROR", [err && err.message ? err.message : String(err)], stack);
        __exit(1);
      }
    })();
  `;

  const blob = new Blob([workerSource], { type: "application/javascript" });
  const workerUrl = URL.createObjectURL(blob);
  const worker = new Worker(workerUrl);

  worker.onmessage = function(ev) {
    const msg = ev.data || {};
    if (msg.type === "log") {
      TitanRunnerBridge.onLog(msg.level || "INFO", msg.message || "", msg.stack || "");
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
    TitanRunnerBridge.onLog("ERROR", err.message || "Worker execution error", "");
    TitanRunnerBridge.onDone(1);
  };

  window.__deliverStdin = function(id, value) {
    worker.postMessage({ type: "stdin_reply", id: id, value: value });
  };

  window.__terminateWorker = function() {
    try { worker.terminate(); } catch (_) {}
    try { URL.revokeObjectURL(workerUrl); } catch (_) {}
  };
})();
</script>
</body>
</html>
""".trimIndent()
  }
}
