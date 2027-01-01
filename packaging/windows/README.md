# Windows Desktop Packaging

VaboTham uses the same Compose Multiplatform JVM desktop target as Linux and packages Windows x64 installers with jpackage (`Msi` and `Exe`). Windows 11 x64 is supported; Windows 10 22H2 is best-effort. ARM64 packaging is not provided yet.

## Build Requirements

- Windows 11 or Windows Server 2025 x64 with JDK 25 (Temurin)
- Git for Windows (Git Bash) for the release/CI shell steps
- WiX Toolset 3.11.2: Compose Multiplatform downloads the pinned toolset automatically through `downloadWix`/`unzipWix`; do not rely on an arbitrary PATH-installed WiX version. To use a local pinned extract, set `WIX_PATH` to its directory.
- Required public build configuration (`DEV-C1`, no hardcoded defaults):
  - `VABOTHAM_SERVER_URL`
  - `CLERK_ISSUER`
  - `CLERK_CLIENT_ID`
  - optional `CLERK_REDIRECT_URI` (default `vabotham://auth/callback`)
  - optional `CLERK_ACCOUNT_PORTAL_URL`
  - `VABOTHAM_REQUIRE_PROD=true` for production release builds (enforces `https://` URLs)

## Build Commands

Run from the repository root in Git Bash on Windows:

```bash
./gradlew :app:desktopApp:createDistributable :app:desktopApp:packageMsi :app:desktopApp:packageExe --no-daemon --console=plain
```

The Linux development workstation cannot build MSI/EXE packages locally; GitHub Actions `windows-2025` builds and verifies them in CI/release.

Outputs:

- App image: `app/desktopApp/build/compose/binaries/main/app/VaboTham/`
- MSI: `app/desktopApp/build/compose/binaries/main/msi/VaboTham-<version>.msi`
- EXE: `app/desktopApp/build/compose/binaries/main/exe/VaboTham-<version>.exe`

Release asset names:

- `vabotham-<version>-windows-x86_64.msi`
- `vabotham-<version>-windows-x86_64.exe`
- Stable aliases used by `/download`: `vabotham-windows-x86_64.msi` and `vabotham-windows-x86_64.exe` (identical copies covered by `SHA256SUMS.txt` and provenance attestations)

## Installer Configuration

- `upgradeUuid` is fixed (`201bd254-d8d6-4ce9-be72-0fdd973b8c2a`) so MSI upgrades replace the previous version; never change it.
- Per-user install (`perUserInstall = true`) under the jpackage default `%LOCALAPPDATA%\VaboTham` (kept separate from the `%LOCALAPPDATA%\VaboThamData` user-data root), no directory chooser (`dirChooser = false`), Start menu group `VaboTham`, and `vabotham.ico` (16–256px multi-size) generated from the brand master.
- Installer license page uses `packaging/windows/LICENSE.txt`; the packaged Windows app image places `LICENSE`, `NOTICE`, `OFL-1.1.txt`, and `UNICODE-3.0.txt` at `app/resources/` (staged by `syncAppResources`, exposed as `compose.application.resources.dir`), alongside JDK `runtime/legal/*` notices and generated OSS licenses. (Linux app-image layouts use `lib/app/resources/` and `lib/runtime/legal/`.)
- JNA (`net.java.dev.jna:jna` and `jna-platform` `5.19.1`) powers Windows Credential Manager and `SystemParametersInfoW`; its POM dual-license is resolved by electing Apache-2.0 in `generateOssLicenses`.

## Runtime Data and Integration

- Config/preferences: `%APPDATA%\VaboTham\config.env` and `%APPDATA%\VaboTham\prefs.properties`
- Cache/logs/diagnostics/PKCE pending state/single-instance files: `%LOCALAPPDATA%\VaboThamData\` (user data only; installed program files live under `%LOCALAPPDATA%\VaboTham\`). Upgrading from a build that stored user data in the install directory starts a fresh `VaboThamData` root (saved sign-in tokens, config/preferences, and protocol registration are unchanged); old legacy data entries are removed by `--cleanup-user-data`.
- Auth secrets: Windows Credential Manager targets `vabotham:access_token`, `vabotham:refresh_token`, `vabotham:user_email` (raw UTF-8 blobs, 2560-byte limit)
- Deep links: per-user `HKCU\Software\Classes\vabotham` registration by the packaged `VaboTham.exe`; development runs skip registration and log a dev warning
- Single instance: `%LOCALAPPDATA%\VaboThamData\single-instance.lock` + ephemeral loopback TCP state with a per-launch token; an unresponsive primary shows a localized warning and exits non-zero
- Notifications: tray icon notifications on the EDT; close-to-tray works with the Windows system tray

## Signing and Verification (Current Status)

Windows installers are currently **not Authenticode-signed**. Every release still publishes a minisign-signed `SHA256SUMS.txt` and GitHub build provenance attestations; never publish a Windows asset without them.

MiniSign verification:

```bash
minisign -V -m SHA256SUMS.txt -p vabotham-minisign.pub -x SHA256SUMS.txt.minisig
sha256sum -c SHA256SUMS.txt
```

On Windows PowerShell compare a downloaded file with the manifest:

```powershell
Get-FileHash -Algorithm SHA256 .\vabotham-<version>-windows-x86_64.msi
Get-Content .\SHA256SUMS.txt
```

Optional build provenance check:

```bash
gh attestation verify vabotham-<version>-windows-x86_64.msi --repo vabotham/VaboTham
```

Install minisign on Windows from the official releases (or `scoop install minisign` / `choco install minisign`). The public key is committed at `tools/release/vabotham-minisign.pub` and mirrored on `vabotham.com`.

## User-Data Cleanup Before Uninstall / Upgrade

Windows Credential Manager entries, `%APPDATA%\VaboTham`, `%LOCALAPPDATA%\VaboThamData`, and the per-user `HKCU\Software\Classes\vabotham` protocol registration are not removed by the standard MSI/EXE uninstaller. Quit VaboTham and run the installed launcher at `%LOCALAPPDATA%\VaboTham\VaboTham.exe` with the cleanup flag before uninstalling:

```powershell
& "$env:LOCALAPPDATA\VaboTham\VaboTham.exe" --cleanup-user-data
```

The cleanup mode removes the three `vabotham:*` Credential Manager targets (with retry), deletes `%APPDATA%\VaboTham` and user data under `%LOCALAPPDATA%\VaboThamData` (cache/logs/diagnostics, PKCE pending state, single-instance state), and deletes `HKCU\Software\Classes\vabotham`. It also removes legacy data entries that older versions stored in `%LOCALAPPDATA%\VaboTham\` without touching installed program files. It retains only the empty `%LOCALAPPDATA%\VaboThamData\single-instance.lock` file so a concurrent primary launch can never end up with an unlinked lock file. It exits non-zero if any cleanup step fails.

## Manual Install / Uninstall Smoke

On a Windows 11 x64 machine or VM, verify before a public release:

1. Install the MSI and EXE per-user without an administrator prompt; confirm `VaboTham` installs under `%LOCALAPPDATA%\VaboTham`, starts, creates no Windows Firewall prompt from loopback IPC, and shows the installer license page.
2. Sign in through Clerk in the system browser and confirm the `vabotham://auth/callback` deep link returns to the running instance.
3. Check tray/close-to-tray behavior, notifications, all nine languages/fonts, file import/export dialogs, and upgrade behavior.
4. Confirm installed resources include `LICENSE`, `NOTICE`, `OFL-1.1.txt`, `UNICODE-3.0.txt`, and `runtime/legal` notices.
5. Sign out, verify the Credential Manager entries are removed on sign-out, then test `--cleanup-user-data` before uninstall and verify `vabotham:*` credentials, `%APPDATA%\VaboTham`, `%LOCALAPPDATA%\VaboThamData` (only the empty `single-instance.lock` may remain), and `HKCU\Software\Classes\vabotham` are gone while installed program files under `%LOCALAPPDATA%\VaboTham` remain untouched (legacy data entries are removed); verify uninstall removes installed files.

## Current Distribution Status

- **Direct downloads:** GitHub Releases provide the minisign-signed and provenance-attested MSI/EXE installers (Authenticode-unsigned currently).
- **WinGet:** no WinGet manifest is currently published.
- **Microsoft Store / MSIX:** no Store/MSIX package is currently available.
