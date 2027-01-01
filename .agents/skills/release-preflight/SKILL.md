---
name: release-preflight
description: Prepare VaboTham release builds, version bumps, tags, or GitHub releases. Use when bumping versions, building signed package artifacts, verifying release signing, or publishing release artifacts.
---

# Release Preflight

1. Inspect version and release sources on `main`: `version.properties` (`VERSION_NAME`, `ANDROID_VERSION_CODE`), `tools/release/bump_version.sh`, `packaging/arch/PKGBUILD` (`pkgver`, `pkgrel`), `app/androidApp/build.gradle.kts`, `app/desktopApp/build.gradle.kts`, `app/webApp/build.gradle.kts`, and `.github/workflows/release.yml`.
2. Bump versions via `./tools/release/bump_version.sh [patch|minor|major|X.Y.Z]` inside a release PR branch; test with `--dry-run` first to validate `version.properties` and `PKGBUILD` parity. Confirm `vX.Y.Z` tag matches `VERSION_NAME` before tagging.
3. Never commit, print, copy, or log keystores, passwords, base64 secrets, or the minisign private key (`DEV-S6`); reference env var names only (`VABOTHAM_ANDROID_*`, `MINISIGN_SECRET_KEY`, `MINISIGN_SECRET_KEY_PASSWORD`, GitHub `release` Environment secrets/vars). Never upload to Google Play while a prior review is active. Never overwrite published release assets; rotate a compromised minisign key by publishing a new patch release with a new public key and announcing the old-key cutoff.
4. Build and verify client artifacts per `.llm/DEV.md` `DEV-Q1`/`DEV-Q7`: run `tools/dev/build-client-artifacts.sh` for standard PR artifacts; run `tools/dev/build-webapp.sh` + `python3 tools/dev/check_webapp.py --require-br` and `python3 tools/dev/check_site.py` when web assets change. Windows MSI/EXE builds run on `windows-2025` (`createDistributable`, `packageMsi`, `packageExe`), not on a Linux host. For Android release/ProGuard changes, run `:app:androidApp:assembleRelease` with production-shaped config and smoke-test the minified APK.
5. Verify `.github/workflows/release.yml` invariants: fail-loudly signing config, APK (`apksigner`) SHA-256 verification against `ANDROID_EXPECTED_APP_SHA256`, `refs/heads/main` / tag guards, `umask 077` temporary keystore/minisign key handling, Windows MSI/EXE release assets, deterministic sorted basename `SHA256SUMS.txt`, minisign Ed25519 signature + public-key verification, fail-closed GitHub provenance attestations, and draft-first publish with no `--clobber`/existing published release overwrite. GitHub releases ship signed `.apk`, Linux packages, and Windows `.msi`/`.exe`; public copy states Windows installers are not yet Authenticode-signed (no pending-signing promises). Keep Google Play store packaging completely off the public GitHub repository (build/sign Play submissions in a private off-repo environment).
6. Report exact artifact paths, sizes, SHA-256 values, commands run, and any skipped steps (for example no Play upload).

References: `.llm/DEV.md` (`DEV-Q1`, `DEV-Q7`, `DEV-K18`), `tools/release/bump_version.sh`, `.github/workflows/release.yml`.
