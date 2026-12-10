#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

VERSION="$(sed -n 's/.*VERSION = "\([^"]*\)".*/\1/p' src/main/java/io/jinit/Brand.java)"
APP_VERSION="${VERSION%%-*}"
[[ -n "$VERSION" ]] || { echo "[package] Não foi possível determinar a versão." >&2; exit 1; }

for tool in jpackage tar zip unzip; do
  command -v "$tool" >/dev/null 2>&1 || {
    echo "[package] $tool não está disponível; instala as ferramentas necessárias." >&2
    exit 1
  }
done

[[ -f dist/jinit.jar ]] || ./scripts/build.sh

echo "[package] A preparar a imagem Linux com runtime incluído..."
rm -rf build/package build/package-input
mkdir -p build/package build/package-input
cp dist/jinit.jar build/package-input/
jpackage --name jinit --app-version "$APP_VERSION" --input build/package-input --main-jar jinit.jar \
  --dest build/package --type app-image --java-options "-Dfile.encoding=UTF-8" \
  --vendor "JInit" --description "Secure Spring Boot project initializer"
cp README.md README.en.md LICENSE scripts/update.sh scripts/update.ps1 build/package/jinit/

LINUX_ARCHIVE="dist/jinit-$VERSION-linux.tar.gz"
SOURCE_ARCHIVE="dist/jinit-$VERSION-source.zip"
rm -f dist/jinit-*-linux.tar.gz dist/jinit-*-source.zip dist/SHA256SUMS.txt

echo "[package] A criar $LINUX_ARCHIVE..."
tar -czf "$LINUX_ARCHIVE" -C build/package jinit

echo "[package] A criar $SOURCE_ARCHIVE..."
SOURCE_TMP="${SOURCE_ARCHIVE}.tmp"
rm -f "$SOURCE_TMP"
zip -qr "$SOURCE_TMP" \
  LICENSE README.md README.en.md pom.xml jinit jinit.bat bin scripts src docs \
  -x '*/target/*' '*/build/*' '*/dist/*' '*/.git/*' '*/.env' '*/.env.*' '*.log' \
     '*/.idea/*' '*/.vscode/*' '*/node_modules/*' '*/.DS_Store' \
     'target/*' 'build/*' 'dist/*' '.git/*' '.env' '.env.*'
mv "$SOURCE_TMP" "$SOURCE_ARCHIVE"

echo "[package] A verificar extracção e permissões..."
APP_CHECK="$(mktemp -d)"
SOURCE_CHECK="$(mktemp -d)"
cleanup() { rm -rf "$APP_CHECK" "$SOURCE_CHECK" build/package build/package-input; }
trap cleanup EXIT
tar -xzf "$LINUX_ARCHIVE" -C "$APP_CHECK"
[[ -x "$APP_CHECK/jinit/bin/jinit" ]] || {
  echo "[package] A imagem Linux não contém um lançador executável." >&2
  exit 1
}
"$APP_CHECK/jinit/bin/jinit" --version >/dev/null

unzip -q "$SOURCE_ARCHIVE" -d "$SOURCE_CHECK"
[[ -x "$SOURCE_CHECK/bin/jinit" && -x "$SOURCE_CHECK/scripts/build.sh" && -x "$SOURCE_CHECK/scripts/package.sh" ]] || {
  echo "[package] O arquivo de código-fonte perdeu permissões executáveis." >&2
  exit 1
}
[[ -f "$SOURCE_CHECK/pom.xml" && -f "$SOURCE_CHECK/src/main/java/io/jinit/JInit.java" ]] || {
  echo "[package] O arquivo de código-fonte está incompleto." >&2
  exit 1
}
if unzip -Z1 "$SOURCE_ARCHIVE" | grep -qE '(^|/)\.env$'; then
  echo "[package] O arquivo de código-fonte contém .env; operação abortada." >&2
  exit 1
fi
if tar -tzf "$LINUX_ARCHIVE" | grep -qE '(^|/)\.env$'; then
  echo "[package] A imagem Linux contém .env; operação abortada." >&2
  exit 1
fi

rm -f dist/jinit.jar
echo "[package] Artefactos:"
ls -lh "$LINUX_ARCHIVE" "$SOURCE_ARCHIVE"
echo "[package] SHA-256:"
sha256sum "$LINUX_ARCHIVE" "$SOURCE_ARCHIVE"
