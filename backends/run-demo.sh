#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mode="${1:-auto}"
if [[ ! -f dist/pixforge-1.2.0.jar ]]; then
    echo "[pixforge] dist not found, run ./build.sh first." >&2
    exit 1
fi
exec java -Dpixforge.accelerator="$mode" -cp 'dist/*' com.pixforge.demo.Demo
