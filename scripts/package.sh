#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
VERSION="$(sed -n 's/.*VERSION = "\([^"]*\)".*/\1/p' src/main/java/io/jinit/Brand.java)"
APP_VERSION="${VERSION%%-*}"
[[ -f dist/jinit.jar ]] || ./scripts/build.sh
rm -rf build/package
mkdir -p build/package
echo "[package] Imagem de aplicação Linux (jpackage)..."
jpackage --name jinit --app-version "$APP_VERSION" --input dist --main-jar jinit.jar \
  --dest build/package --type app-image --java-options "-Dfile.encoding=UTF-8"
tar -czf "dist/jinit-$VERSION-linux.tar.gz" -C build/package jinit
echo "[package] Distribuível: dist/jinit-$VERSION-linux.tar.gz"
if command -v dpkg-deb >/dev/null 2>&1; then
  echo "[package] Gerando pacote .deb (pode exigir fakeroot)..."
  jpackage --name jinit --app-version "$APP_VERSION" --input dist --main-jar jinit.jar \
    --dest build/package --type deb --linux-shortcut 2>/dev/null || echo "[package] .deb não gerado neste ambiente."
fi
echo "[package] SHA-256:"
sha256sum dist/*.tar.gz dist/*.deb 2>/dev/null || true
