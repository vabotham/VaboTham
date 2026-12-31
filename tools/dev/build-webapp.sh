#!/usr/bin/env bash
# Build the Kotlin/Wasm Web App and prepare a deployable static bundle with Brotli siblings.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$repo_root"

./gradlew :app:webApp:wasmJsBrowserDistribution --console=plain

src="$repo_root/app/webApp/build/dist/wasmJs/productionExecutable"
out="$repo_root/app/webApp/build/webapp"
rm -rf "$out"
mkdir -p "$out"

# Copy deployable runtime assets, leaving source maps out of the upload.
( cd "$src" && find . -type f ! -name '*.map' ! -name '*.br' -print0 | while IFS= read -r -d '' f; do
    mkdir -p "$out/$(dirname "$f")"
    cp "$f" "$out/$f"
  done
)
cp "$repo_root/app/webApp/src/wasmJsMain/resources/_headers" "$out/_headers"
cp "$repo_root/app/webApp/src/wasmJsMain/resources/_redirects" "$out/_redirects"

node "$repo_root/tools/dev/brotli_webapp.mjs" "$out"
python3 "$repo_root/tools/dev/check_webapp.py" "$out" --require-br

printf 'Web App bundle: %s\n' "$out"
