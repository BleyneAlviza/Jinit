#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
./scripts/build.sh
if ! command -v mvn >/dev/null 2>&1; then
  echo "[testes] Maven não está instalado. As verificações offline passaram; JUnit 5 não foi executado." >&2
  echo "[testes] Instala Maven 3.9+ ou executa este comando num ambiente com Maven para completar a suite." >&2
  exit 2
fi
echo "[testes] JUnit 5 (Maven)"
mvn -q test
echo "[testes] Concluídos sem falhas."
