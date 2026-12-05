#!/usr/bin/env bash
set -Eeuo pipefail
PREFIX="${JINIT_PREFIX:-$HOME/.local}"
BIN="$PREFIX/bin"
LIB="$PREFIX/lib/jinit"
rm -f "$BIN/jinit" "$LIB/jinit.jar"
rmdir "$LIB" "$PREFIX/lib" 2>/dev/null || true
echo "Removido: $BIN/jinit"
