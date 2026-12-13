#!/usr/bin/env bash
# Linux updater integration tests against a loopback fake GitHub API.
# Uses only temporary directories; never touches a real installation.
set -Eeuo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
SERVER_DIR="$TMP/server"
mkdir -p "$SERVER_DIR/files"

cat > "$TMP/server.py" <<'PY'
import http.server, json, os, sys
serve_dir, port_file = sys.argv[1], sys.argv[2]
class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == "/releases/latest":
            with open(os.path.join(serve_dir, "spec.json"), "rb") as fh:
                body = fh.read()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        elif self.path.startswith("/files/"):
            name = os.path.basename(self.path)
            path = os.path.join(serve_dir, "files", name)
            if not os.path.isfile(path):
                self.send_response(404); self.end_headers(); return
            with open(path, "rb") as fh:
                body = fh.read()
            self.send_response(200)
            self.send_header("Content-Type", "application/octet-stream")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        else:
            self.send_response(404); self.end_headers()
    def log_message(self, *args):
        pass
server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
with open(port_file, "w", encoding="utf-8") as fh:
    fh.write(str(server.server_address[1]))
server.serve_forever()
PY

python3 "$TMP/server.py" "$SERVER_DIR" "$TMP/port" &
SERVER_PID=$!
cleanup() {
  kill "$SERVER_PID" 2>/dev/null || true
  rm -rf "$TMP"
}
trap cleanup EXIT
for _ in $(seq 1 50); do [[ -s "$TMP/port" ]] && break; sleep 0.1; done
PORT="$(cat "$TMP/port")"
API_URL="http://127.0.0.1:$PORT/releases/latest"
echo "[test-update] fake API on $API_URL"

failures=0
check() { # name condition-result(0/1)
  if [[ "$2" -eq 0 ]]; then echo "PASS: $1"; else echo "FAIL: $1"; failures=$((failures + 1)); fi
}

make_install() { # dir version
  rm -rf "$1"
  mkdir -p "$1/app/bin"
  printf '#!/bin/sh\necho "jinit %s"\n' "$2" > "$1/app/bin/jinit"
  chmod +x "$1/app/bin/jinit"
  cp "$ROOT/scripts/update.sh" "$1/app/update.sh"
  printf 'user-data\n' > "$1/keep.txt"
}

make_release() { # version mode(good|badsum|missingbin|missingfile|badurl|queryurl)
  local version="$1" mode="$2"
  local pkg="$TMP/pkg"
  rm -rf "$pkg" "$SERVER_DIR/files"
  mkdir -p "$pkg/jinit/bin" "$SERVER_DIR/files"
  if [[ "$mode" != "missingbin" ]]; then
    printf '#!/bin/sh\necho "jinit %s"\n' "$version" > "$pkg/jinit/bin/jinit"
    chmod +x "$pkg/jinit/bin/jinit"
  fi
  cp "$ROOT/scripts/update.sh" "$pkg/jinit/update.sh"
  tar -czf "$SERVER_DIR/files/jinit-$version-linux.tar.gz" -C "$pkg" jinit
  local sum
  sum="$(sha256sum "$SERVER_DIR/files/jinit-$version-linux.tar.gz" | awk '{print $1}')"
  if [[ "$mode" == "badsum" ]]; then
    sum="0000000000000000000000000000000000000000000000000000000000000000"
  fi
  printf '%s  jinit-%s-linux.tar.gz\n' "$sum" "$version" > "$SERVER_DIR/files/SHA256SUMS.txt"
  local archive_name="jinit-$version-linux.tar.gz"
  local archive_url="http://127.0.0.1:$PORT/files/$archive_name"
  if [[ "$mode" == "missingfile" ]]; then
    archive_url="http://127.0.0.1:$PORT/files/does-not-exist.tar.gz"
  elif [[ "$mode" == "badurl" ]]; then
    archive_url="https://github.com.evil.example/BleyneAlviza/Jinit/releases/download/v$version/$archive_name"
  elif [[ "$mode" == "queryurl" ]]; then
    archive_url="https://github.com/BleyneAlviza/Jinit/releases/download/v$version/$archive_name?redirect=https://evil.example"
  fi
  cat > "$SERVER_DIR/spec.json" <<JSON
{"tag_name": "v$version", "assets": [
  {"name": "jinit-$version-linux.tar.gz", "browser_download_url": "$archive_url"},
  {"name": "SHA256SUMS.txt", "browser_download_url": "http://127.0.0.1:$PORT/files/SHA256SUMS.txt"}
]}
JSON
}

run_updater() { # install-dir logfile -> rc
  local install_dir="$1" log="$2"
  set +e
  JINIT_RELEASE_API="$API_URL" HOME="$TMP/home" bash "$install_dir/app/update.sh" > "$log" 2>&1
  local rc=$?
  set -e
  return $rc
}

installed_version() { "$1/app/bin/jinit" --version 2>/dev/null | awk '{print $2}'; }

# --- token must travel via curl config file, never argv ---
if grep -q 'curl.conf' "$ROOT/scripts/update.sh" && ! grep -q 'AUTH_ARGS' "$ROOT/scripts/update.sh"; then
  check "token is passed via curl config file, not argv" 0
else
  check "token is passed via curl config file, not argv" 1
fi

# --- 1. successful update ---
make_install "$TMP/i1" "1.0.0"
make_release "2.0.0" "good"
if run_updater "$TMP/i1" "$TMP/log1"; then rc1=0; else rc1=1; fi
ok=0
[[ "$rc1" -eq 0 ]] && [[ "$(installed_version "$TMP/i1")" == "2.0.0" ]] \
  && [[ "$(cat "$TMP/i1/keep.txt")" == "user-data" ]] \
  && [[ ! -e "$TMP/i1/app.new" && ! -e "$TMP/i1/app.old" ]] && ok=1
[[ "$ok" -eq 1 ]]; check "successful update replaces app and preserves user data" $((1 - ok))

# --- 2. bad checksum leaves installation untouched ---
make_install "$TMP/i2" "1.0.0"
make_release "2.0.0" "badsum"
if run_updater "$TMP/i2" "$TMP/log2"; then rc2=0; else rc2=1; fi
ok=0
[[ "$rc2" -ne 0 ]] && [[ "$(installed_version "$TMP/i2")" == "1.0.0" ]] && ok=1
[[ "$ok" -eq 1 ]]; check "invalid checksum aborts without changes" $((1 - ok))

# --- 3. already latest is a no-op ---
make_install "$TMP/i3" "2.0.0"
make_release "2.0.0" "good"
if run_updater "$TMP/i3" "$TMP/log3"; then rc3=0; else rc3=1; fi
ok=0
[[ "$rc3" -eq 0 ]] && grep -q "Já tens a versão 2.0.0" "$TMP/log3" \
  && [[ "$(installed_version "$TMP/i3")" == "2.0.0" ]] && ok=1
[[ "$ok" -eq 1 ]]; check "already-latest short-circuits" $((1 - ok))

# --- 4. invalid archive (no launcher) leaves installation untouched ---
make_install "$TMP/i4" "1.0.0"
make_release "2.0.0" "missingbin"
if run_updater "$TMP/i4" "$TMP/log4"; then rc4=0; else rc4=1; fi
ok=0
[[ "$rc4" -ne 0 ]] && [[ "$(installed_version "$TMP/i4")" == "1.0.0" ]] && ok=1
[[ "$ok" -eq 1 ]]; check "invalid archive aborts without changes" $((1 - ok))

# --- 5. failed download leaves installation untouched ---
make_install "$TMP/i5" "1.0.0"
make_release "2.0.0" "missingfile"
if run_updater "$TMP/i5" "$TMP/log5"; then rc5=0; else rc5=1; fi
ok=0
[[ "$rc5" -ne 0 ]] && [[ "$(installed_version "$TMP/i5")" == "1.0.0" ]] \
  && [[ "$(cat "$TMP/i5/keep.txt")" == "user-data" ]] && ok=1
[[ "$ok" -eq 1 ]]; check "failed download aborts without changes" $((1 - ok))

# --- 6. an asset URL with a lookalike GitHub host is rejected --- 
make_install "$TMP/i6" "1.0.0"
make_release "2.0.0" "badurl"
if run_updater "$TMP/i6" "$TMP/log6"; then rc6=0; else rc6=1; fi
ok=0
[[ "$rc6" -ne 0 ]] && [[ "$(installed_version "$TMP/i6")" == "1.0.0" ]] && ok=1
[[ "$ok" -eq 1 ]]; check "lookalike GitHub asset origin is rejected" $((1 - ok))

# --- 7. unexpected query string on an otherwise trusted asset is rejected ---
make_install "$TMP/i7" "1.0.0"
make_release "2.0.0" "queryurl"
if run_updater "$TMP/i7" "$TMP/log7"; then rc7=0; else rc7=1; fi
ok=0
[[ "$rc7" -ne 0 ]] && [[ "$(installed_version "$TMP/i7")" == "1.0.0" ]] && ok=1
[[ "$ok" -eq 1 ]]; check "unexpected GitHub asset query is rejected" $((1 - ok))

if [[ "$failures" -gt 0 ]]; then
  echo "[test-update] $failures scenario(s) failed" >&2
  exit 1
fi
echo "[test-update] all scenarios passed"
