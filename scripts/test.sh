#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
./scripts/build.sh
echo "[testes] JUnit 5 (Maven)"
mvn -q test
echo "[testes] Concluídos sem falhas."
