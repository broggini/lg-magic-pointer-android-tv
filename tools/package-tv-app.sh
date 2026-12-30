#!/bin/sh
# Packages the TV app into an .ipk with the webOS CLI (ares-package).
# Usage: tools/package-tv-app.sh <output folder> [title shown on the TV]
set -e
cd "$(dirname "$0")/.."
OUT=${1:?usage: package-tv-app.sh <output folder> [title]}
[ -f tv-app/config.js ] || { echo "tv-app/config.js is missing: run box/install.sh first or copy config.example.js"; exit 1; }
TMP=$(mktemp -d)
cp -r tv-app/. "$TMP/"
rm -f "$TMP/config.example.js"
if [ -n "$2" ]; then
  node -e 'const f=process.argv[1],j=JSON.parse(require("fs").readFileSync(f));j.title=process.argv[2];require("fs").writeFileSync(f,JSON.stringify(j,null,2))' "$TMP/appinfo.json" "$2"
fi
mkdir -p "$OUT"
ares-package -o "$OUT" "$TMP"
rm -r "$TMP"
