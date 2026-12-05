#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
[[ -f "$ROOT/dist/jinit.jar" ]] || "$ROOT/scripts/build.sh"
mkdir -p "$HOME/.local/bin" "$HOME/.local/lib/jinit"
install -m 644 "$ROOT/dist/jinit.jar" "$HOME/.local/lib/jinit/jinit.jar"
cat > "$HOME/.local/bin/jinit" <<'LAUNCHER'
#!/usr/bin/env bash
set -Eeuo pipefail
JAR="$HOME/.local/lib/jinit/jinit.jar"
if ! command -v java >/dev/null 2>&1; then echo "Java não encontrado no PATH." >&2; exit 127; fi
exec java -jar "$JAR" "$@"
LAUNCHER
chmod 755 "$HOME/.local/bin/jinit"
echo "Instalado em ~/.local/bin/jinit"
if [[ ":$PATH:" != *":$HOME/.local/bin:"* ]]; then
  echo 'Adiciona ao PATH: export PATH="$HOME/.local/bin:$PATH"'
fi
