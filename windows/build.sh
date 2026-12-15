#!/usr/bin/env bash
# Builds nova-windows.exe. Run from anywhere: ./windows/build.sh [version]
set -euo pipefail
cd "$(dirname "$0")"
V="${1:-$(cat VERSION)}"
rm -rf embedded && mkdir -p embedded/edge
cp ../modules/blocklist/main.js embedded/blocklist.js
for f in ../extensions/edge/*; do
  n=$(basename "$f")
  [[ -f "$f" && "$n" != README.md ]] && cp "$f" embedded/edge/
done
GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags "-s -w -H windowsgui -X main.version=$V" -o nova-windows.exe .
echo "built nova-windows.exe $V"
