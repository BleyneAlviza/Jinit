#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
PREFIX="$HOME/.local"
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
PROFILE="$HOME/.bashrc"
case "$SHELL" in */zsh) PROFILE="$HOME/.zshrc" ;; esac
MARKER="# >>> jinit user path >>>"
if ! grep -Fq "$MARKER" "$PROFILE" 2>/dev/null; then
  {
    printf '\n%s\n' "$MARKER"
    printf 'export PATH="%s:$PATH"\n' "$BIN"
    printf '%s\n' "# <<< jinit user path <<<"
  } >> "$PROFILE"
fi
echo "Instalado em $BIN/jinit"
if [[ ":$PATH:" != *":$BIN:"* ]]; then
  echo "Para usar já neste terminal: export PATH=\"$BIN:\$PATH\""
  echo "A alteração permanente foi adicionada a $PROFILE; abre um novo terminal ou executa: source \"$PROFILE\""
else
  echo "Comando disponível: jinit --version"
fi
