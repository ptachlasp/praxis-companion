#!/bin/sh
# Bundles the Quick Task page, and the code that runs lists on the phone (0.3.0), from Praxis's source
# into the app's assets.
# Usage: web/build.sh [path to praxis source] (default /home/claude/praxis)
set -e
SRC=${1:-/home/claude/praxis}
HERE=$(cd "$(dirname "$0")" && pwd)
OUT="$HERE/../app/src/main/assets"
mkdir -p "$OUT"
sed "s#/home/claude/praxis/#$SRC/#g" "$HERE/quickadd.ts" > "$HERE/.quickadd.build.ts"
"$SRC/node_modules/.bin/esbuild" "$HERE/.quickadd.build.ts" --bundle --format=iife --target=chrome90 --minify \
  --alias:obsidian="$HERE/obsidian-stub.ts" --outfile="$OUT/quickadd.js" --log-level=warning
rm "$HERE/.quickadd.build.ts"
for f in lists noteReader; do sed "s#/home/claude/praxis/#$SRC/#g; s#\"./noteReader\"#\"./.noteReader.build\"#" "$HERE/$f.ts" > "$HERE/.$f.build.ts"; done
"$SRC/node_modules/.bin/esbuild" "$HERE/.lists.build.ts" --bundle --format=iife --target=chrome90 --minify \
  --platform=browser --outfile="$OUT/lists.js" --log-level=warning
rm "$HERE/.lists.build.ts" "$HERE/.noteReader.build.ts"
install -m 644 "$HERE/yaml-licence.txt" "$OUT/"
install -m 644 "$HERE/quickadd.html" "$HERE/quickadd.css" "$OUT/"
install -m 644 "$SRC/styles.css" "$OUT/praxis.css"
echo "web assets in $OUT"
