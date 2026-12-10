#!/usr/bin/env bash
set -Eeuo pipefail
OWNER="BleyneAlviza"
REPOSITORY="Jinit"
APP_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INSTALL_ROOT="$(dirname "$APP_DIR")"
API="https://api.github.com/repos/$OWNER/$REPOSITORY/releases/latest"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
AUTH_ARGS=()
if [[ -n "${JINIT_GITHUB_TOKEN:-}" ]]; then AUTH_ARGS=(-H "Authorization: Bearer $JINIT_GITHUB_TOKEN"); fi
for tool in curl python3 tar sha256sum; do
  command -v "$tool" >/dev/null 2>&1 || { echo "[jinit] Requisito em falta: $tool" >&2; exit 1; }
done
echo "[jinit] A consultar a última versão..."
if ! curl -fsSL --retry 2 "${AUTH_ARGS[@]}" -H "Accept: application/vnd.github+json" "$API" -o "$TMP/release.json"; then
  echo "[jinit] Não foi possível consultar o GitHub. O repositório pode ser privado; define JINIT_GITHUB_TOKEN com acesso de leitura." >&2
  exit 1
fi
python3 - "$TMP/release.json" > "$TMP/assets.txt" <<'PY'
import json, re, sys
release = json.load(open(sys.argv[1], encoding="utf-8"))
tag = release.get("tag_name", "")
if not re.fullmatch(r"v?\\d+\\.\\d+\\.\\d+(?:-[0-9A-Za-z.-]+)?", tag):
    raise SystemExit("O nome da versão da release não é válido.")
version = tag[1:] if tag.startswith("v") else tag
assets = {a.get("name"): a.get("browser_download_url") for a in release.get("assets", [])}
archive = f"jinit-{version}-linux.tar.gz"
checksums = "SHA256SUMS.txt"
if archive not in assets or checksums not in assets:
    raise SystemExit("A release não contém o pacote Linux e SHA256SUMS.txt esperados.")
urls = (assets[archive], assets[checksums])
if any(not isinstance(url, str) or not url.startswith("https://github.com/") for url in urls):
    raise SystemExit("A release contém um URL de download inesperado.")
for value in (version, archive, assets[archive], assets[checksums]):
    print(value)
PY
mapfile -t ASSETS < "$TMP/assets.txt"
VERSION="${ASSETS[0]}"
ARCHIVE="${ASSETS[1]}"
ARCHIVE_URL="${ASSETS[2]}"
CHECKSUM_URL="${ASSETS[3]}"
echo "[jinit] A descarregar JInit $VERSION..."
curl -fsSL --retry 2 "${AUTH_ARGS[@]}" "$ARCHIVE_URL" -o "$TMP/$ARCHIVE"
curl -fsSL --retry 2 "${AUTH_ARGS[@]}" "$CHECKSUM_URL" -o "$TMP/SHA256SUMS.txt"
(cd "$TMP" && grep -F "  $ARCHIVE" SHA256SUMS.txt | sha256sum --check --status) || {
  echo "[jinit] SHA-256 inválido. A instalação actual não foi alterada." >&2; exit 1;
}
if tar -tzf "$TMP/$ARCHIVE" | grep -Eq '(^/|(^|/)\.\.(/|$))'; then
  echo "[jinit] O pacote contém caminhos de extracção inválidos." >&2; exit 1;
fi
mkdir "$TMP/extracted"
tar -xzf "$TMP/$ARCHIVE" -C "$TMP/extracted"
NEW_APP="$TMP/extracted/jinit"
[[ -x "$NEW_APP/bin/jinit" ]] || { echo "[jinit] App-image Linux inválida." >&2; exit 1; }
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
