#!/usr/bin/env bash
# Bump VaboTham client version in version.properties and packaging/arch/PKGBUILD.
# Usage: ./tools/release/bump_version.sh [patch|minor|major|X.Y.Z] [--dry-run]
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
version_file="$repo_root/version.properties"
pkgbuild_file="$repo_root/packaging/arch/PKGBUILD"
semver_regex='^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$'

usage() {
  cat <<'EOF'
Usage: tools/release/bump_version.sh [patch|minor|major|X.Y.Z] [--dry-run]

Examples:
  tools/release/bump_version.sh patch       # 0.1.14 -> 0.1.15, versionCode +1
  tools/release/bump_version.sh minor       # 0.1.14 -> 0.2.0,  versionCode +1
  tools/release/bump_version.sh major       # 0.1.14 -> 1.0.0,  versionCode +1
  tools/release/bump_version.sh 0.2.0       # explicit SemVer,  versionCode +1
  tools/release/bump_version.sh patch --dry-run
EOF
}

mode="patch"
dry_run=false
seen_mode=false

for arg in "$@"; do
  case "$arg" in
    -h|--help)
      usage
      exit 0
      ;;
    --dry-run)
      dry_run=true
      ;;
    patch|minor|major)
      if $seen_mode; then
        echo "Duplicate bump target: $arg" >&2
        exit 1
      fi
      mode="$arg"
      seen_mode=true
      ;;
    *)
      if [[ "$arg" =~ $semver_regex ]]; then
        if $seen_mode; then
          echo "Duplicate bump target: $arg" >&2
          exit 1
        fi
        mode="$arg"
        seen_mode=true
      else
        echo "Invalid argument: $arg (expected patch, minor, major, or SemVer X.Y.Z without leading zeroes)" >&2
        usage >&2
        exit 1
      fi
      ;;
  esac
done

[[ -f "$version_file" ]] || { echo "Missing $version_file" >&2; exit 1; }
[[ -f "$pkgbuild_file" ]] || { echo "Missing $pkgbuild_file" >&2; exit 1; }

current_version="$(grep -E '^VERSION_NAME=' "$version_file" | head -n1 | cut -d= -f2- | tr -d '[:space:]' || true)"
current_code="$(grep -E '^ANDROID_VERSION_CODE=' "$version_file" | head -n1 | cut -d= -f2- | tr -d '[:space:]' || true)"

[[ "$current_version" =~ $semver_regex ]] || {
  echo "Invalid or missing VERSION_NAME in $version_file: '$current_version'" >&2
  exit 1
}
major=$((10#${BASH_REMATCH[1]}))
minor=$((10#${BASH_REMATCH[2]}))
patch=$((10#${BASH_REMATCH[3]}))

[[ "$current_code" =~ ^[0-9]+$ ]] && (( 10#$current_code > 0 )) || {
  echo "Invalid or missing ANDROID_VERSION_CODE in $version_file: '$current_code'" >&2
  exit 1
}

case "$mode" in
  patch)
    next_version="${major}.${minor}.$((patch + 1))"
    ;;
  minor)
    next_version="${major}.$((minor + 1)).0"
    ;;
  major)
    next_version="$((major + 1)).0.0"
    ;;
  *)
    next_version="$mode"
    if [[ "$next_version" =~ $semver_regex ]]; then
      next_maj=$((10#${BASH_REMATCH[1]}))
      next_min=$((10#${BASH_REMATCH[2]}))
      next_pat=$((10#${BASH_REMATCH[3]}))
      if (( next_maj < major || (next_maj == major && next_min < minor) || (next_maj == major && next_min == minor && next_pat <= patch) )); then
        echo "Explicit version $next_version must be strictly greater than current VERSION_NAME ($current_version)." >&2
        exit 1
      fi
    fi
    ;;
esac

next_code=$((10#$current_code + 1))

python3 - "$version_file" "$pkgbuild_file" "$current_version" "$next_version" "$next_code" "$dry_run" <<'PY'
import os
import pathlib
import re
import sys
import tempfile

version_path = pathlib.Path(sys.argv[1])
pkgbuild_path = pathlib.Path(sys.argv[2])
current_ver = sys.argv[3]
next_ver = sys.argv[4]
next_code = sys.argv[5]
dry_run = sys.argv[6].lower() == "true"

version_content = (
    "# Single source of truth for VaboTham client release versioning.\n"
    "# Bump via tools/release/bump_version.sh in a release PR before tagging vX.Y.Z.\n"
    f"VERSION_NAME={next_ver}\n"
    f"ANDROID_VERSION_CODE={next_code}\n"
)

pkgbuild_text = pkgbuild_path.read_text(encoding="utf-8")
pkgver_matches = re.findall(r"(?m)^pkgver=(.*)$", pkgbuild_text)
pkgrel_matches = re.findall(r"(?m)^pkgrel=(.*)$", pkgbuild_text)
if len(pkgver_matches) != 1 or len(pkgrel_matches) != 1:
    raise SystemExit(
        f"Expected exactly 1 pkgver and 1 pkgrel line in {pkgbuild_path} "
        f"(matched pkgver={len(pkgver_matches)}, pkgrel={len(pkgrel_matches)})."
    )
current_pkgver = pkgver_matches[0].strip()
if current_pkgver != current_ver:
    raise SystemExit(
        f"PKGBUILD pkgver ({current_pkgver}) does not match {version_path} VERSION_NAME ({current_ver})."
    )

new_pkgbuild, count_ver = re.subn(r"(?m)^pkgver=.*$", f"pkgver={next_ver}", pkgbuild_text)
new_pkgbuild, count_rel = re.subn(r"(?m)^pkgrel=.*$", "pkgrel=1", new_pkgbuild)
if count_ver != 1 or count_rel != 1:
    raise SystemExit(
        f"Failed to update pkgver/pkgrel cleanly in {pkgbuild_path} "
        f"(matched pkgver={count_ver}, pkgrel={count_rel})."
    )

def atomic_write(target: pathlib.Path, content: str) -> None:
    fd, tmp_name = tempfile.mkstemp(prefix=f".{target.name}.", dir=target.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            fh.write(content)
        os.replace(tmp_name, target)
    except Exception:
        if os.path.exists(tmp_name):
            os.unlink(tmp_name)
        raise

if not dry_run:
    atomic_write(version_path, version_content)
    atomic_write(pkgbuild_path, new_pkgbuild)
PY

echo "Version:      $current_version -> $next_version"
echo "versionCode:  $((10#$current_code)) -> $next_code"

if $dry_run; then
  echo "(dry-run: validated version.properties and packaging/arch/PKGBUILD; no files modified)"
else
  echo "Updated version.properties and packaging/arch/PKGBUILD."
  echo "Next steps: review git diff, open & merge the release PR, then tag v$next_version on main."
fi
