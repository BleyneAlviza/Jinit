#!/usr/bin/env bash
set -Eeuo pipefail
OWNER="BleyneAlviza"
REPOSITORY="Jinit"
APP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INSTALL_ROOT="$(dirname "$APP_DIR")"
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
echo "[jinit] A consultar a última versão..."
if ! curl -fsSL --retry 2 "${CURL_CONFIG_ARGS[@]}" -H "Accept: application/vnd.github+json" "$API" -o "$TMP/release.json"; then
  echo "[jinit] Não foi possível consultar o GitHub. O repositório pode ser privado; define JINIT_GITHUB_TOKEN com acesso de leitura." >&2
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
from urllib.parse import urlsplit
api_origin = urlsplit(os.environ.get("JINIT_RELEASE_API", ""))
test_mode = (api_origin.scheme == "http"
             and api_origin.hostname in ("127.0.0.1", "localhost")
             and api_origin.port is not None)
def url_allowed(url):
    if not isinstance(url, str):
        return False
    try:
        parsed = urlsplit(url)
        port = parsed.port
    except ValueError:
        return False
    if (parsed.scheme == "https" and parsed.hostname == "github.com"
            and port in (None, 443) and parsed.username is None
            and parsed.password is None and parsed.path.startswith(
                "/BleyneAlviza/Jinit/releases/download/")
            and not parsed.query and not parsed.fragment):
        return True
    return (test_mode and parsed.scheme == "http"
            and parsed.hostname == api_origin.hostname and port == api_origin.port
            and parsed.username is None and parsed.password is None
            and parsed.path.startswith("/files/") and not parsed.query and not parsed.fragment)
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
CURRENT_VERSION="$("$APP_DIR/bin/jinit" --version 2>/dev/null | sed -n 's/.*jinit \([0-9][^[:space:]]*\).*/\1/p' | head -n 1 || true)"
if [[ -n "$CURRENT_VERSION" && "$CURRENT_VERSION" == "$VERSION" ]]; then
  echo "[jinit] Já tens a versão $VERSION instalada; nada a actualizar."
  exit 0
fi
echo "[jinit] A descarregar JInit $VERSION..."
curl -fsSL --retry 2 "${CURL_CONFIG_ARGS[@]}" "$ARCHIVE_URL" -o "$TMP/$ARCHIVE"
curl -fsSL --retry 2 "${CURL_CONFIG_ARGS[@]}" "$CHECKSUM_URL" -o "$TMP/SHA256SUMS.txt"
(cd "$TMP" && grep -F "  $ARCHIVE" SHA256SUMS.txt | sha256sum --check --status) || {
  echo "[jinit] SHA-256 inválido. A instalação actual não foi alterada." >&2; exit 1;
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
NEW_APP="$TMP/extracted/jinit"
[[ -x "$NEW_APP/bin/jinit" && ! -L "$NEW_APP/bin/jinit" ]] || { echo "[jinit] App-image Linux inválida." >&2; exit 1; }
"$NEW_APP/bin/jinit" --version | grep -F "jinit $VERSION" >/dev/null || {
  echo "[jinit] A versão do executável não corresponde à release." >&2; exit 1;
}
mkdir -p "$INSTALL_ROOT"
rm -rf "$INSTALL_ROOT/app.new" "$INSTALL_ROOT/app.old"
cp -a "$NEW_APP" "$INSTALL_ROOT/app.new"
if [[ -d "$APP_DIR" ]]; then mv "$APP_DIR" "$INSTALL_ROOT/app.old"; fi
if ! mv "$INSTALL_ROOT/app.new" "$APP_DIR"; then
  [[ ! -d "$INSTALL_ROOT/app.old" ]] || mv "$INSTALL_ROOT/app.old" "$APP_DIR"
  exit 1
fi
rm -rf "$INSTALL_ROOT/app.old"
echo "[jinit] Actualização concluída: JInit $VERSION"
"$APP_DIR/bin/jinit" --version
