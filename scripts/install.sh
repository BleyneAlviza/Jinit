#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
PREFIX="${JINIT_PREFIX:-$HOME/.local}"
BIN="$PREFIX/bin"
LIB="$PREFIX/lib/jinit"
[[ -f "$ROOT/dist/jinit.jar" ]] || "$ROOT/scripts/build.sh"
mkdir -p "$BIN" "$LIB"
install -m 644 "$ROOT/dist/jinit.jar" "$LIB/jinit.jar"
cat > "$BIN/jinit" <<LAUNCHER
#!/usr/bin/env bash
set -Eeuo pipefail
JAR="$LIB/jinit.jar"
if ! command -v java >/dev/null 2>&1; then echo "Java não encontrado no PATH." >&2; exit 127; fi
exec java -Dfile.encoding=UTF-8 -jar "\$JAR" "\$@"
LAUNCHER
chmod 755 "$BIN/jinit"
echo "Instalado em $BIN/jinit"
if [[ ":$PATH:" != *":$BIN:"* ]]; then
  echo "Adiciona ao PATH: export PATH=\"$BIN:\$PATH\""
fi
