#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

PREFIX="${JINIT_PREFIX:-$HOME/.local}"
BIN="$PREFIX/bin"
LIB="$PREFIX/lib/jinit"
VERSION="$(sed -n 's/.*VERSION = "\([^"]*\)".*/\1/p' src/main/java/io/jinit/Brand.java)"
[[ -n "$VERSION" ]] || { echo "[jinit] Não foi possível determinar a versão." >&2; exit 1; }

ARCHIVE="${JINIT_PACKAGE:-$ROOT/dist/jinit-$VERSION-linux.tar.gz}"
if [[ ! -f "$ARCHIVE" ]]; then
  echo "[jinit] App-image Linux não encontrada; a criar o pacote com runtime incluído..." >&2
  "$ROOT/scripts/package.sh"
fi
[[ -f "$ARCHIVE" ]] || { echo "[jinit] Pacote Linux não encontrado: $ARCHIVE" >&2; exit 1; }

TMP="$(mktemp -d)"
cleanup() { rm -rf "$TMP"; }
trap cleanup EXIT
tar -xzf "$ARCHIVE" -C "$TMP"
APP_SOURCE="$TMP/jinit"
[[ -x "$APP_SOURCE/bin/jinit" ]] || {
  echo "[jinit] O pacote não contém um launcher Linux executável." >&2
  exit 1
}

mkdir -p "$BIN" "$LIB"
rm -rf "$LIB/app"
cp -a "$APP_SOURCE" "$LIB/app"

cat > "$BIN/jinit" <<LAUNCHER
#!/usr/bin/env bash
set -Eeuo pipefail
APP="$LIB/app/bin/jinit"
if [[ ! -x "\$APP" ]]; then
  echo "Instalação JInit incompleta: launcher não encontrado." >&2
  exit 1
fi
if [[ "\${1:-}" == "update" ]]; then
  shift
  exec bash "$LIB/app/update.sh" "\$@"
fi
exec "\$APP" "\$@"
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
echo "A app-image inclui o runtime Java; não precisas de Java no PATH para executar JInit."
if [[ ":$PATH:" != *":$BIN:"* ]]; then
  echo "Para usar já neste terminal: export PATH=\"$BIN:\$PATH\""
  echo "A alteração permanente foi adicionada a $PROFILE; abre um novo terminal ou executa: source \"$PROFILE\""
else
  echo "Comando disponível: jinit --version"
fi
