#!/usr/bin/env bash
set -Eeuo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
JAVA_RELEASE="21"
command -v javac >/dev/null 2>&1 || { echo "JDK 21+ é necessário." >&2; exit 1; }
mkdir -p build/classes dist
rm -rf build/classes/*
javac --release "$JAVA_RELEASE" -encoding UTF-8 -d build/classes src/main/java/io/jinit/JInit.java
cat > build/MANIFEST.MF <<'MANIFEST'
Manifest-Version: 1.0
Main-Class: io.jinit.JInit
Implementation-Title: jinit
Implementation-Version: 0.2.0-rc1
MANIFEST
jar --create --file dist/jinit.jar --manifest build/MANIFEST.MF -C build/classes .
echo "Construído: $ROOT/dist/jinit.jar"
java -jar dist/jinit.jar self-test
