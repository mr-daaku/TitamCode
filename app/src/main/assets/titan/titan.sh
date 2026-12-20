#!/usr/bin/env bash
# TitanCode guest CLI (`titan`) — installed to /usr/local/bin/titan inside Debian trixie rootfs.
set -euo pipefail

TITAN_CFG_DIR="/usr/local/lib/titan-user"
MIRROR_FILE="$TITAN_CFG_DIR/mirror.url"
CATALOG_FILE="/usr/local/share/titan/catalog.json"
DEFAULT_MIRROR="http://deb.debian.org/debian"

mkdir -p "$TITAN_CFG_DIR"

get_mirror() {
  if [[ -f "$MIRROR_FILE" ]]; then
    cat "$MIRROR_FILE"
  else
    echo "$DEFAULT_MIRROR"
  fi
}

set_mirror() {
  local url="${1:-}"
  if [[ ! "$url" =~ ^https?:// ]]; then
    echo "Error: mirror URL must start with http:// or https://" >&2
    exit 1
  fi
  echo "$url" > "$MIRROR_FILE"
  cat > /etc/apt/sources.list <<EOF
deb $url trixie main contrib non-free-firmware
deb $url trixie-updates main contrib non-free-firmware
EOF
  echo "Mirror updated to: $url"
}

check_bin() {
  command -v "$1" >/dev/null 2>&1
}

list_langs() {
  local as_json=0
  [[ "${1:-}" == "--json" ]] && as_json=1
  if check_bin python3 && [[ -f "$CATALOG_FILE" ]]; then
    python3 - "$CATALOG_FILE" "$as_json" <<'PY'
import json, shutil, sys
cat = json.load(open(sys.argv[1]))
as_json = sys.argv[2] == "1"
out = []
for p in cat.get("packages", []):
    installed = shutil.which(p.get("binaryCheck", "")) is not None
    out.append({"id": p["id"], "name": p["name"], "version": p["version"], "installed": installed, "sizeMb": p["sizeMb"]})
if as_json:
    print(json.dumps(out, indent=2))
else:
    for item in out:
        mark = "[installed]" if item["installed"] else "[available]"
        print(f"{item['id']:<20} {item['version']:<10} {mark:<12} ~{item['sizeMb']} MB  {item['name']}")
PY
  else
    for pair in "nodejs:node" "python3:python3" "build-essential:gcc" "clang:clang" "go:go" "rust:rustc" "java:javac" "ruby:ruby" "php:php" "lua:lua5.4" "perl:perl" "sqlite:sqlite3" "git-lfs:git-lfs" "ffmpeg:ffmpeg" "imagemagick:convert"; do
      id="${pair%%:*}"; bin="${pair##*:}"
      if check_bin "$bin"; then st="installed"; else st="available"; fi
      if [[ "$as_json" == "1" ]]; then
        echo "{\"id\":\"$id\",\"installed\":$([[ $st == installed ]] && echo true || echo false)}"
      else
        printf "%-20s [%s]\n" "$id" "$st"
      fi
    done
  fi
}

install_lang() {
  local spec="${1:-}"
  if [[ -z "$spec" ]]; then
    echo "Usage: titan lang install <id>[@version]" >&2
    exit 1
  fi
  local id="${spec%%@*}"
  local ver=""
  [[ "$spec" == *"@"* ]] && ver="${spec#*@}"

  case "$id" in
    nodejs)
      if [[ -n "$ver" && "$ver" != "debian" ]]; then
        if check_bin fnm; then
          fnm install "$ver" && fnm default "$ver"
          exit 0
        fi
        echo "Hint: Installing Debian nodejs/npm (install fnm for exact Node @$ver switching)."
      fi
      apt-get update && apt-get install -y nodejs npm
      ;;
    corepack) corepack enable && corepack prepare pnpm@latest --activate ;;
    python3) apt-get update && apt-get install -y python3 python3-pip python3-venv ;;
    build-essential) apt-get update && apt-get install -y build-essential cmake pkg-config ;;
    clang) apt-get update && apt-get install -y clang lld ;;
    go) apt-get update && apt-get install -y golang-go ;;
    rust) apt-get update && apt-get install -y rustc cargo ;;
    java) apt-get update && apt-get install -y default-jdk-headless ;;
    kotlin-gradle) apt-get update && apt-get install -y default-jdk-headless kotlin gradle ;;
    ruby) apt-get update && apt-get install -y ruby-full ;;
    php) apt-get update && apt-get install -y php-cli php-curl php-mbstring ;;
    lua) apt-get update && apt-get install -y lua5.4 ;;
    perl) apt-get update && apt-get install -y perl ;;
    dotnet) apt-get update && apt-get install -y dotnet-sdk-8.0 ;;
    sqlite) apt-get update && apt-get install -y sqlite3 ;;
    postgresql-client) apt-get update && apt-get install -y postgresql-client ;;
    redis-tools) apt-get update && apt-get install -y redis-tools ;;
    git-lfs) apt-get update && apt-get install -y git-lfs && git lfs install ;;
    ffmpeg) apt-get update && apt-get install -y ffmpeg ;;
    imagemagick) apt-get update && apt-get install -y imagemagick ;;
    *)
      echo "Unknown language/tool id: $id (run 'titan lang list')" >&2
      exit 1
      ;;
  esac
}

remove_lang() {
  local id="${1:-}"
  if [[ -z "$id" ]]; then
    echo "Usage: titan lang remove <id>" >&2
    exit 1
  fi
  case "$id" in
    nodejs) apt-get remove -y nodejs npm && apt-get autoremove -y ;;
    corepack) corepack disable ;;
    python3) apt-get remove -y python3-venv python3-pip && apt-get autoremove -y ;;
    build-essential) apt-get remove -y build-essential cmake pkg-config && apt-get autoremove -y ;;
    clang) apt-get remove -y clang lld && apt-get autoremove -y ;;
    go) apt-get remove -y golang-go && apt-get autoremove -y ;;
    rust) apt-get remove -y rustc cargo && apt-get autoremove -y ;;
    java) apt-get remove -y default-jdk-headless && apt-get autoremove -y ;;
    kotlin-gradle) apt-get remove -y kotlin gradle && apt-get autoremove -y ;;
    ruby) apt-get remove -y ruby-full && apt-get autoremove -y ;;
    php) apt-get remove -y php-cli php-curl php-mbstring && apt-get autoremove -y ;;
    lua) apt-get remove -y lua5.4 && apt-get autoremove -y ;;
    perl) apt-get remove -y perl ;;
    dotnet) apt-get remove -y dotnet-sdk-8.0 ;;
    sqlite) apt-get remove -y sqlite3 ;;
    postgresql-client) apt-get remove -y postgresql-client && apt-get autoremove -y ;;
    redis-tools) apt-get remove -y redis-tools ;;
    git-lfs) apt-get remove -y git-lfs ;;
    ffmpeg) apt-get remove -y ffmpeg && apt-get autoremove -y ;;
    imagemagick) apt-get remove -y imagemagick && apt-get autoremove -y ;;
    *) echo "Unknown id: $id" >&2; exit 1 ;;
  esac
}

use_lang() {
  local spec="${1:-}"
  local id="${spec%%@*}"
  local ver="${spec#*@}"
  if [[ "$id" == "nodejs" && -n "$ver" && "$ver" != "$spec" ]]; then
    if check_bin fnm; then
      fnm use "$ver"
    else
      echo "fnm is not installed; active Node version is: $(node -v 2>/dev/null || echo 'missing')"
    fi
  else
    echo "Usage: titan lang use nodejs@<version>"
  fi
}

run_doctor() {
  local as_json=0
  [[ "${1:-}" == "--json" ]] && as_json=1
  local arch; arch="$(uname -m)"
  local dns; dns="$(grep -m1 '^nameserver ' /etc/resolv.conf 2>/dev/null | awk '{print $2}' || echo 'none')"
  local free_mb; free_mb="$(df -Pm /workspace 2>/dev/null | awk 'NR==2{print $4}' || echo 0)"
  local node_v; node_v="$(node -v 2>/dev/null || echo 'missing')"
  local py_v; py_v="$(python3 -V 2>/dev/null || echo 'missing')"
  local git_v; git_v="$(git --version 2>/dev/null || echo 'missing')"
  local pwsh_v; pwsh_v="$(pwsh -v 2>/dev/null || echo 'missing')"

  if [[ "$as_json" == "1" ]]; then
    cat <<EOF
{
  "arch": "$arch",
  "dns": "$dns",
  "freeMb": $free_mb,
  "node": "$node_v",
  "python": "$py_v",
  "git": "$git_v",
  "pwsh": "$pwsh_v",
  "mirror": "$(get_mirror)"
}
EOF
  else
    echo "TitanCode guest doctor"
    echo "  Arch:       $arch"
    echo "  Free space: ${free_mb} MB"
    echo "  DNS:        $dns"
    echo "  Mirror:     $(get_mirror)"
    echo "  Node:       $node_v"
    echo "  Python:     $py_v"
    echo "  Git:        $git_v"
    echo "  PowerShell: $pwsh_v"
  fi
}

pack_cmd() {
  local sub="${1:-}"
  shift || true
  case "$sub" in
    export)
      local id="${1:-}"
      local out="${2:-${id}.titanpack}"
      if [[ -z "$id" ]]; then echo "Usage: titan pack export <id> [out.titanpack]" >&2; exit 1; fi
      local bin; bin="$(command -v "$id" || true)"
      local tmp; tmp="$(mktemp -d)"
      echo "{\"id\":\"$id\",\"createdAt\":\"$(date -u +%FT%TZ)\",\"binary\":\"$bin\"}" > "$tmp/manifest.json"
      tar -czf "$out" -C "$tmp" manifest.json
      rm -rf "$tmp"
      echo "Exported metadata pack to $out (full offline binary packs require apt cache archives)."
      ;;
    import)
      local file="${1:-}"
      if [[ ! -f "$file" ]]; then echo "File not found: $file" >&2; exit 1; fi
      local tmp; tmp="$(mktemp -d)"
      tar -xzf "$file" -C "$tmp"
      if [[ -f "$tmp/manifest.json" ]]; then
        cat "$tmp/manifest.json"
      fi
      if ls "$tmp"/*.deb >/dev/null 2>&1; then
        dpkg -i "$tmp"/*.deb || apt-get install -f -y
      fi
      rm -rf "$tmp"
      echo "Imported pack: $file"
      ;;
    *) echo "Usage: titan pack export|import ..." >&2; exit 1 ;;
  esac
}

input_test() {
  echo "TitanCode input-test: press keys to inspect raw hex bytes ('q' to exit)."
  local old_state
  old_state="$(stty -g)"
  trap 'stty "$old_state"' EXIT
  stty raw -echo
  while true; do
    local ch
    ch="$(dd bs=1 count=1 2>/dev/null || true)"
    [[ "$ch" == "q" || -z "$ch" ]] && break
    local hex
    hex="$(printf '%s' "$ch" | od -An -tx1 | tr -d ' \n')"
    printf "0x%s " "$hex"
  done
  printf "\r\nDone.\r\n"
}

case "${1:-}" in
  lang)
    sub="${2:-}"; shift 2 || true
    case "$sub" in
      list) list_langs "${1:-}" ;;
      install) install_lang "${1:-}" ;;
      remove) remove_lang "${1:-}" ;;
      use) use_lang "${1:-}" ;;
      *) echo "Usage: titan lang list|install|remove|use" >&2; exit 1 ;;
    esac
    ;;
  doctor) shift; run_doctor "${1:-}" ;;
  mirror)
    sub="${2:-}"; shift 2 || true
    case "$sub" in
      get) get_mirror ;;
      set) set_mirror "${1:-}" ;;
      *) echo "Usage: titan mirror get|set <url>" >&2; exit 1 ;;
    esac
    ;;
  pack) shift; pack_cmd "$@" ;;
  input-test) input_test ;;
  *)
    echo "TitanCode CLI (v0.2.0)"
    echo "Commands:"
    echo "  titan lang list [--json]"
    echo "  titan lang install <id>[@ver]"
    echo "  titan lang remove <id>"
    echo "  titan lang use <id>@<ver>"
    echo "  titan doctor [--json]"
    echo "  titan mirror get | set <url>"
    echo "  titan pack export <id> [out.titanpack]"
    echo "  titan pack import <file.titanpack>"
    echo "  titan input-test"
    ;;
esac
