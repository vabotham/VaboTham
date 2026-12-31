#!/usr/bin/env bash
# Build the fresh installable artifacts required by DEV-Q7 for every handoff.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$repo_root"

./gradlew :app:desktopApp:createDistributable :app:androidApp:assembleDebug --console=plain

(cd "$repo_root/packaging/arch" && makepkg -f >/dev/null)

apk="$repo_root/app/androidApp/build/outputs/apk/debug/androidApp-debug.apk"
desktop="$repo_root/app/desktopApp/build/compose/binaries/main/app/VaboTham"
pkg="$(find "$repo_root/packaging/arch" -maxdepth 1 -type f -name 'vabotham-[0-9]*.pkg.tar.zst' -printf '%T@ %p\n' | sort -nr | head -n1 | cut -d' ' -f2-)"

[[ -x "$desktop/bin/VaboTham" ]] || { echo "Missing desktop app image launcher: $desktop/bin/VaboTham" >&2; exit 1; }
[[ -d "$desktop/lib/runtime/legal/java.base" ]] || { echo "Missing JDK runtime/legal notices: $desktop/lib/runtime/legal/java.base" >&2; exit 1; }
for required in LICENSE NOTICE OFL-1.1.txt UNICODE-3.0.txt; do
  found="$(find "$desktop" -type f -name "$required" | head -n1)"
  [[ -n "$found" ]] || { echo "Missing packaged desktop resource: $required" >&2; exit 1; }
done
grep -Fq '"net.java.dev.jna:jna"' "$repo_root/shared/build/generated/ossLicenses/kotlin/com/vabotham/shared/licenses/OssLicenses.kt" || { echo "Missing JNA OSS license entry" >&2; exit 1; }
[[ -f "$apk" ]] || { echo "Missing debug APK: $apk" >&2; exit 1; }
[[ -f "$pkg" ]] || { echo "Missing Arch package under $repo_root/packaging/arch" >&2; exit 1; }

printf 'Desktop app image: %s\n' "$desktop"
printf 'Arch package: %s\n' "$pkg"
printf 'Android debug APK: %s\n' "$apk"
