#!/usr/bin/env python3
"""Static invariant checks for Windows CI and release integrity workflows."""

from __future__ import annotations

import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CI = ROOT / ".github" / "workflows" / "ci.yml"
RELEASE = ROOT / ".github" / "workflows" / "release.yml"


def main() -> int:
    errors: list[str] = []
    ci = CI.read_text(encoding="utf-8").replace("\r\n", "\n")
    release = RELEASE.read_text(encoding="utf-8").replace("\r\n", "\n")

    for needle in (
        "name: Windows Desktop Build & Tests",
        "runs-on: windows-2025",
        "unzipWix",
        ":app:desktopApp:packageMsi",
        ":app:desktopApp:packageExe",
        "app/resources/$f",
        "runtime/legal/java.base",
        "windows-desktop-build-artifacts",
    ):
        if needle not in ci:
            errors.append(f"ci.yml missing Windows build invariant: {needle}")

    if "--clobber" in release:
        errors.append("release.yml must not use --clobber")

    for needle in (
        "windows-release:",
        "needs: [verify, android-release, linux-release, windows-release]",
        "actions/attest-build-provenance@",
        "gh attestation verify",
        "SHA256SUMS.txt.minisig",
        "MINISIGN_SECRET_KEY",
        "Refusing to modify existing published release",
        "releases?per_page=100",
        "any(.[]; .draft != true)",
        "gh release create \"${TAG}\"",
        "--draft",
        "gh release edit \"${TAG}\"",
        "--draft=false",
    ):
        if needle not in release:
            errors.append(f"release.yml missing release invariant: {needle}")

    if "--draft=false" in release:
        draft_create = release.find("--draft\n")
        attest = release.find("actions/attest-build-provenance@")
        verify = release.find("gh attestation verify")
        publish = release.find("--draft=false")
        if draft_create < 0 or attest < 0 or verify < 0 or publish < 0:
            errors.append("release.yml missing draft/attestation/publish ordering markers")
        elif not (draft_create < publish and attest < publish and verify < publish):
            errors.append("release.yml must draft, attest, and verify before publishing")

    if not release.find("attest-build-provenance") < release.find("Publish draft-first GitHub Release"):
        errors.append("attestation step must precede publishing the draft release")

    for needle in (
        "SHA256SUMS.txt",
        "find . -maxdepth 1 -type f",
        "LC_ALL=C sort",
        "sha256sum",
    ):
        if needle not in release:
            errors.append(f"release.yml missing checksum invariant: {needle}")

    for alias in (
        "vabotham-windows-x86_64.msi",
        "vabotham-windows-x86_64.exe",
        "vabotham-linux-x86_64.deb",
        "vabotham-linux-x86_64.rpm",
        "vabotham-linux-x86_64.pkg.tar.zst",
        "vabotham-linux-x86_64.tar.gz",
        "vabotham-android.apk",
    ):
        if alias not in release:
            errors.append(f"release.yml missing stable download alias: {alias}")

    if errors:
        print("RELEASE WORKFLOW CHECK FAILED:", file=sys.stderr)
        for error in errors:
            print(f" - {error}", file=sys.stderr)
        return 1
    print("RELEASE WORKFLOW CHECK OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
