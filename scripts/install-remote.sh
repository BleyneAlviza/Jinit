#!/usr/bin/env bash
set -Eeuo pipefail
OWNER="BleyneAlviza"
REPOSITORY="Jinit"
PREFIX="${JINIT_PREFIX:-$HOME/.local}"
BIN="$PREFIX/bin"
LIB="$PREFIX/lib/jinit"
API="${JINIT_RELEASE_API:-https://api.github.com/repos/$OWNER/$REPOSITORY/releases/latest}"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
CURL_CONFIG_ARGS=()
if [[ -n "${JINIT_GITHUB_TOKEN:-}" ]]; then
  if [[ ! "$JINIT_GITHUB_TOKEN" =~ ^[A-Za-z0-9._-]+$ ]]; then
    echo "[jinit] JINIT_GITHUB_TOKEN contém caracteres inválidos." >&2; exit 1
  fi
  printf 'header = "Authorization: Bearer %s"\n' "$JINIT_GITHUB_TOKEN" > "$TMP/curl.conf"
  chmod 600 "$TMP/curl.conf"
  CURL_CONFIG_ARGS=(-K "$TMP/curl.conf")
fi
for tool in curl python3 tar sha256sum; do
  command -v "$tool" >/dev/null 2>&1 || { echo "[jinit] Requisito em falta: $tool" >&2; exit 1; }
done
echo "[jinit] A procurar a última release..."
if ! curl -fsSL --retry 2 "${CURL_CONFIG_ARGS[@]}" -H "Accept: application/vnd.github+json" "$API" -o "$TMP/release.json"; then
  echo "[jinit] Não foi possível ler a release. Para repositório privado define JINIT_GITHUB_TOKEN." >&2
  exit 1
fi
python3 - "$TMP/release.json" > "$TMP/assets.txt" <<'PY'
import json, re, sys
release = json.load(open(sys.argv[1], encoding="utf-8"))
tag = release.get("tag_name", "")
if not re.fullmatch(r"v?\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?", tag):
    raise SystemExit("O nome da versão da release não é válido.")
version = tag[1:] if tag.startswith("v") else tag
assets = {a.get("name"): a.get("browser_download_url") for a in release.get("assets", [])}
archive = f"jinit-{version}-linux.tar.gz"
checksums = "SHA256SUMS.txt"
if archive not in assets or checksums not in assets:
    raise SystemExit("A release não contém o pacote Linux e SHA256SUMS.txt esperados.")
urls = (assets[archive], assets[checksums])
import os
test_mode = bool(os.environ.get("JINIT_RELEASE_API"))
def url_allowed(url):
    if not isinstance(url, str):
        return False
    if url.startswith("https://github.com/"):
        return True
    return test_mode and (url.startswith("http://127.0.0.1") or url.startswith("http://localhost"))
if any(not url_allowed(url) for url in urls):
    raise SystemExit("A release contém um URL de download inesperado.")
for value in (version, archive, assets[archive], assets[checksums]):
    print(value)
PY
mapfile -t ASSETS < "$TMP/assets.txt"
VERSION="${ASSETS[0]}"
ARCHIVE="${ASSETS[1]}"
ARCHIVE_URL="${ASSETS[2]}"
CHECKSUM_URL="${ASSETS[3]}"
curl -fsSL --retry 2 "${CURL_CONFIG_ARGS[@]}" "$ARCHIVE_URL" -o "$TMP/$ARCHIVE"
curl -fsSL --retry 2 "${CURL_CONFIG_ARGS[@]}" "$CHECKSUM_URL" -o "$TMP/SHA256SUMS.txt"
(cd "$TMP" && grep -F "  $ARCHIVE" SHA256SUMS.txt | sha256sum --check --status) || {
  echo "[jinit] SHA-256 inválido; instalação cancelada." >&2; exit 1;
}
if tar -tzf "$TMP/$ARCHIVE" | grep -Eq '(^/|(^|/)\.\.(/|$))'; then
  echo "[jinit] O pacote contém caminhos de extracção inválidos." >&2; exit 1;
fi
python3 - "$TMP/$ARCHIVE" <<'PY'
import os, sys, tarfile
with tarfile.open(sys.argv[1], "r:gz") as tar:
    for member in tar.getmembers():
        if member.issym() or member.islnk():
            target = member.linkname
            resolved = os.path.normpath(os.path.join(os.path.dirname(member.name), target))
            if target.startswith("/") or resolved == ".." or resolved.startswith("../"):
                raise SystemExit("O pacote contém uma ligação para fora da árvore de instalação.")
PY
mkdir "$TMP/extracted"
tar -xzf "$TMP/$ARCHIVE" -C "$TMP/extracted"
APP_SOURCE="$TMP/extracted/jinit"
[[ -x "$APP_SOURCE/bin/jinit" && ! -L "$APP_SOURCE/bin/jinit" && -f "$APP_SOURCE/update.sh" ]] || {
  echo "[jinit] App-image inválida ou sem suporte de actualização." >&2; exit 1;
}
"$APP_SOURCE/bin/jinit" --version | grep -F "jinit $VERSION" >/dev/null
mkdir -p "$BIN" "$LIB"
rm -rf "$LIB/app.new" "$LIB/app.old"
cp -a "$APP_SOURCE" "$LIB/app.new"
[[ ! -d "$LIB/app" ]] || mv "$LIB/app" "$LIB/app.old"
if ! mv "$LIB/app.new" "$LIB/app"; then
  [[ ! -d "$LIB/app.old" ]] || mv "$LIB/app.old" "$LIB/app"
  exit 1
fi
rm -rf "$LIB/app.old"
cat > "$BIN/jinit" <<LAUNCHER
#!/usr/bin/env bash
set -Eeuo pipefail
if [[ "\${1:-}" == "update" ]]; then
  shift
  exec bash "$LIB/app/update.sh" "\$@"
fi
exec "$LIB/app/bin/jinit" "\$@"
LAUNCHER
chmod 755 "$BIN/jinit"
PROFILE="$HOME/.bashrc"
case "$SHELL" in */zsh) PROFILE="$HOME/.zshrc" ;; esac
MARKER="# >>> jinit user path >>>"
if ! grep -Fq "$MARKER" "$PROFILE" 2>/dev/null; then
  { printf '\n%s\n' "$MARKER"; printf 'export PATH="%s:$PATH"\n' "$BIN"; printf '%s\n' "# <<< jinit user path <<<"; } >> "$PROFILE"
fi
echo "[jinit] JInit $VERSION instalado em $BIN/jinit"
echo "[jinit] Abre um terminal novo ou executa: export PATH=\"$BIN:\$PATH\""
echo "[jinit] Para actualizar futuramente: jinit update"
