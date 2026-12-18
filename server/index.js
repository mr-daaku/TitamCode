const http = require("http");
const os = require("os");
const express = require("express");
const { WebSocketServer } = require("ws");
const pty = require("node-pty");

const PORT = Number(process.env.PORT || 7070);
const AUTH_TOKEN = process.env.TITANCODE_TOKEN || "titancode-dev-token";
const SHELL = process.env.SHELL || (os.platform() === "win32" ? "powershell.exe" : "bash");

const app = express();
app.get("/health", (_req, res) => {
  res.json({ status: "ok", shell: SHELL });
});

const server = http.createServer(app);
const wss = new WebSocketServer({ server });

wss.on("connection", (ws, req) => {
  const url = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);
  const queryToken = url.searchParams.get("token");
  const authHeader = req.headers.authorization || "";
  const bearerToken = authHeader.startsWith("Bearer ") ? authHeader.slice(7) : null;
  const providedToken = bearerToken || queryToken;

  if (AUTH_TOKEN && providedToken !== AUTH_TOKEN) {
    ws.close(4001, "Unauthorized: invalid token");
    return;
  }

  const cols = Math.max(20, Number(url.searchParams.get("cols") || 80));
  const rows = Math.max(10, Number(url.searchParams.get("rows") || 24));

  const ptyProcess = pty.spawn(SHELL, [], {
    name: "xterm-256color",
    cols,
    rows,
    cwd: process.env.HOME || process.cwd(),
    env: { ...process.env, TERM: "xterm-256color" },
  });

  ptyProcess.onData((data) => {
    if (ws.readyState === ws.OPEN) {
      ws.send(JSON.stringify({ type: "output", data }));
    }
  });

  ptyProcess.onExit(({ exitCode }) => {
    if (ws.readyState === ws.OPEN) {
      ws.send(JSON.stringify({ type: "output", data: `\r\n[Process exited (${exitCode})]\r\n` }));
      ws.close(1000, "Shell exited");
    }
  });

  ws.on("message", (raw) => {
    try {
      const msg = JSON.parse(raw.toString());
      if (msg.type === "input" && typeof msg.data === "string") {
        ptyProcess.write(msg.data);
      } else if (msg.type === "resize" && Number.isFinite(msg.cols) && Number.isFinite(msg.rows)) {
        ptyProcess.resize(Math.max(10, msg.cols), Math.max(4, msg.rows));
      }
    } catch {
      ptyProcess.write(raw.toString());
    }
  });

  ws.on("close", () => {
    ptyProcess.kill();
  });
});

server.listen(PORT, "0.0.0.0", () => {
  console.log(`TitanCode PTY WebSocket server listening on ws://0.0.0.0:${PORT}`);
  console.log(`Auth token: ${AUTH_TOKEN}`);
});
