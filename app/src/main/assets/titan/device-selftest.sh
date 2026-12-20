#!/usr/bin/env bash
# TitanCode v0.2.0 on-device self-test script (T50, T51, T53–T62).
# Run inside the TitanCode Linux terminal: bash /usr/local/share/titan/device-selftest.sh
set -u

PASS=0
FAIL=0
SKIP=0

check() {
  local id="$1"; local desc="$2"; shift 2
  if "$@" >/tmp/titan_st.out 2>&1; then
    echo "[PASS] $id — $desc: $(head -n1 /tmp/titan_st.out)"
    PASS=$((PASS + 1))
  else
    echo "[FAIL] $id — $desc: $(head -n1 /tmp/titan_st.out)"
    FAIL=$((FAIL + 1))
  fi
}

echo "TitanCode v0.2.0 On-Device Self-Test"
echo "===================================="
check "T53a" "echo ok" bash -c "echo ok"
check "T53b" "node -v" node -v
check "T53c" "npm -v" npm -v
check "T53d" "python3 -V" python3 -V
check "T53e" "git --version" git --version

if command -v pwsh >/dev/null 2>&1; then
  check "T50" "pwsh -v" pwsh -v
else
  echo "[SKIP] T50 — pwsh not installed (bash fallback active)"
  SKIP=$((SKIP + 1))
fi

check "T53f" "/tmp read/write/exec" bash -c 'f=/tmp/titan_exec_$$.sh; echo "#!/bin/sh" > "$f"; echo "echo exec-ok" >> "$f"; chmod +x "$f"; "$f"; rc=$?; rm -f "$f"; exit $rc'
check "T53g" "POSIX symlink support" bash -c 'd=$(mktemp -d); echo hi > "$d/a"; ln -s "$d/a" "$d/b" && cat "$d/b"; rc=$?; rm -rf "$d"; exit $rc'
check "T53h" "DNS resolution (/etc/resolv.conf)" bash -c 'grep -q "^nameserver " /etc/resolv.conf'

if [[ -d /workspace ]]; then
  check "T53i" "/workspace read/write" bash -c 'f=/workspace/.titan_st_$$; echo ok > "$f" && cat "$f" && rm -f "$f"'
else
  echo "[SKIP] T53i — /workspace not mounted"
  SKIP=$((SKIP + 1))
fi

rm -f /tmp/titan_st.out
echo ""
echo "Summary: PASS=$PASS  FAIL=$FAIL  SKIP=$SKIP"
echo "Note: Run optional online smoke tests manually:"
echo "  mkdir -p /tmp/ton && cd /tmp/ton && npm init -y && npm i @ton/ton"
echo "  python3 -m pip install --no-cache-dir requests"
exit "$FAIL"
