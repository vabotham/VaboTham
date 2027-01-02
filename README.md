<p align="center">
  <a href="https://vabotham.com"><img src="assets/brand/vabotham_logo_512.png" alt="VaboTham logo" width="96" /></a>
</p>

<h1 align="center">VaboTham</h1>

<p align="center">
  <strong>Boards · Reminders · Focus</strong><br />
  Simple task boards, repeating reminders, and a focus timer across Web, Windows, Linux, and Android.
</p>

<p align="center">
  <a href="https://github.com/vabotham/VaboTham/actions/workflows/ci.yml"><img src="https://github.com/vabotham/VaboTham/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI status" /></a>
  <a href="https://github.com/vabotham/VaboTham/releases/latest"><img src="https://img.shields.io/github/v/release/vabotham/VaboTham?style=flat-square" alt="Latest release" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-AGPL--3.0--or--later-blue.svg?style=flat-square" alt="AGPL-3.0-or-later license" /></a>
  <a href="https://vabotham.com"><img src="https://img.shields.io/badge/website-vabotham.com-blue.svg?style=flat-square" alt="VaboTham website" /></a>
</p>

<p align="center">
  <a href="https://vabotham.com/">
    <img src="web/site/assets/img/vabotham-desktop-board-dark.webp" alt="VaboTham desktop board with To Do, In Progress, and Done lists" width="900" />
  </a>
</p>

<p align="center">
  <a href="https://vabotham.com/">Website</a> |
  <a href="https://vabotham.com/app/">Open Web App</a> |
  <a href="https://vabotham.com/download">Download</a> |
  <a href="https://github.com/vabotham/VaboTham/discussions">Discussions</a>
</p>

VaboTham is an open-source, privacy-first personal task organizer for planning boards, repeating reminders, and focused work across devices.

- **Website & Web App:** [vabotham.com](https://vabotham.com) · [Open Web App](https://vabotham.com/app/) · [Download VaboTham](https://vabotham.com/download)
- **Privacy & Terms:** [Privacy Policy](https://vabotham.com/privacy) · [Terms of Service](https://vabotham.com/terms) · [Account Deletion](https://vabotham.com/delete-account)
- **Community & Support:** [GitHub Discussions](https://github.com/vabotham/VaboTham/discussions) · `support@vabotham.com` · [Security Policy](SECURITY.md)
- **Source & License:** [github.com/vabotham/VaboTham](https://github.com/vabotham/VaboTham) · [AGPL-3.0-or-later](LICENSE) (with Android SDK/Play Services linking permission in [NOTICE](NOTICE))

## Contents

- [Features](#features)
- [Using & Installing VaboTham](#using--installing-vabotham)
- [Self-Hosting the Server](#self-hosting-the-server)
- [Building from Source](#building-from-source)
- [Contributing & Docs](#contributing--docs)
- [Known Limitations](#known-limitations)
- [License](#license)

---

## Features

- **Boards, Lists & Tasks:** Customizable board colors and subtle backgrounds, collapsible lists, list task limits, Done-list completion flow, tag filtering, checklists, and Markdown notes with live preview.
- **Trello Import, Duplicate & Templates:** Import existing Trello `.json` boards or start from localized board templates (*Simple board*, *Weekly planner*, *Daily routines*, *Study & learning*, *Weekly review*), save tasks as reusable templates, and duplicate a task with the details you want (description, tags, checklist).
- **Agenda & Reminders:** Cross-board Overdue / Today / Upcoming Agenda view plus Google Keep–style one-time and repeating reminders (`Daily`, `Weekly`, `Monthly`, `Yearly`) with native Android alarms and Windows/Linux desktop notifications.
- **Focus Timer & Insights:** Distraction-free countdown timer with offline queueing and crash recovery, daily stacked breakdown chart, top-10 time-by-task summary, session history with 1-click repeat, and an unfiltered 12-month activity heatmap.
- **Real-Time Multi-Device Sync:** Live server-sent events (SSE) with delta sync, compensating Undo/Redo, and per-user offline read-only cache.
- **9 Languages:** English, Español, 简体中文, हिन्दी, Français, Português (Brasil), ไทย, বাংলা, and 日本語.
- **Privacy-First:** No ads, no tracking cookies, and crash reports are opt-in and off by default.

---

## Using & Installing VaboTham

### Hosted Service (`vabotham.com`)

| Platform | Description | Link |
| --- | --- | --- |
| 🌐 **Web App** | Use VaboTham in Chrome or Firefox — no install needed. | [Open Web App](https://vabotham.com/app/) |
| 🪟 **Windows Desktop** | Windows 11 x64 (`MSI` or `EXE` installers; Windows 10 22H2 best-effort). | [Download Windows installers](https://vabotham.com/download) · [Releases](https://github.com/vabotham/VaboTham/releases/latest) |
| 🐧 **Linux Desktop** | Install from `.tar.gz`, `.deb`, `.rpm`, or Arch `.pkg.tar.zst` packages. | [Download Linux packages](https://vabotham.com/download) · [Releases](https://github.com/vabotham/VaboTham/releases/latest) |
| 🤖 **Android** | Join the Android testers group on Google Play, opt in to the test, or download the signed APK directly. | [Join testers group](https://groups.google.com/g/vabotham-app-testers) · [Opt in on Google Play](https://play.google.com/apps/testing/com.vabotham.app) · [Download APK](https://vabotham.com/download) |

Release files: `vabotham-<version>-windows-x86_64.msi`, `vabotham-<version>-windows-x86_64.exe`, `vabotham-<version>-linux-x86_64.tar.gz`, `.deb`, `.rpm`, the Arch `.pkg.tar.zst` package, and `vabotham-android-<version>.apk`, plus `SHA256SUMS.txt` and `SHA256SUMS.txt.minisig`. Each release also publishes stable-name copies for the direct links on [vabotham.com/download](https://vabotham.com/download): `vabotham-windows-x86_64.msi`/`.exe`, `vabotham-linux-x86_64.deb`/`.rpm`/`.pkg.tar.zst`/`.tar.gz`, and `vabotham-android.apk`; the signed manifest and provenance attestations cover both names.

Packaging details: [Windows packaging guide](packaging/windows/README.md) · [Linux packaging guide](packaging/linux/README.md) · [Arch PKGBUILD](packaging/arch/PKGBUILD).

**Windows uninstall cleanup:** The Windows installer/uninstaller manages installed program files only. Before uninstalling, quit VaboTham and run the installed `%LOCALAPPDATA%\VaboTham\VaboTham.exe --cleanup-user-data` to remove Windows Credential Manager entries (`vabotham:*`), `%APPDATA%\VaboTham`, user data under `%LOCALAPPDATA%\VaboThamData` (cache/logs/diagnostics; retaining only the empty `single-instance.lock` file to avoid a concurrent-launch race), legacy data entries that older versions stored in `%LOCALAPPDATA%\VaboTham\` without touching installed program files, and the per-user `vabotham://` protocol registration.

### Verifying Downloads

Every release publishes `SHA256SUMS.txt` with a detached minisign Ed25519 signature (`SHA256SUMS.txt.minisig`). The public key is committed at [`tools/release/vabotham-minisign.pub`](tools/release/vabotham-minisign.pub) and mirrored at [vabotham.com/vabotham-minisign.pub](https://vabotham.com/vabotham-minisign.pub).

- Verify the signed manifest with minisign (install it from the official minisign releases, or with `scoop install minisign` / `choco install minisign` on Windows):

  ```bash
  minisign -V -m SHA256SUMS.txt -p vabotham-minisign.pub -x SHA256SUMS.txt.minisig
  ```

- Verify a file checksum:
  - Linux/macOS: `sha256sum -c SHA256SUMS.txt`
  - Windows PowerShell: `Get-FileHash -Algorithm SHA256 .\vabotham-<version>-windows-x86_64.msi` and compare the hash with the matching line in `SHA256SUMS.txt`.
- Release signing and key rotation details: [`tools/release/README.md`](tools/release/README.md).
- Optional GitHub build provenance check:

  ```bash
  gh attestation verify vabotham-<version>-windows-x86_64.msi --repo vabotham/VaboTham
  ```

Windows installers are not yet Authenticode-signed; minisign-signed checksums and provenance attestations are the current release integrity checks.

---

## Self-Hosting the Server

You can run your own VaboTham backend (`server/`) against any **PostgreSQL 18** database and **Clerk** authentication instance.

### Prerequisites
- **PostgreSQL 18** (Flyway automatically applies migrations `V1`–`V23` on startup; existing V1–V5 schemas baseline cleanly at `V5`)
- **Clerk** application (OAuth 2.0 / RS256 JWKS)
- **JDK 25** or **Docker** (`server/Dockerfile`)

### Quick Start

1. Copy the example config and fill in your values (never commit `server/.env`):

   ```bash
   cp server/.env.example server/.env
   ```

   Required variables:

   | Variable | Purpose |
   | --- | --- |
   | `DATABASE_URL` | `postgresql://USER:PASSWORD@HOST:5432/DB?sslmode=require` (non-local hosts require `sslmode=require`/`verify-ca`/`verify-full`) |
   | `CLERK_ISSUER` | Your Clerk Frontend API issuer URL |
   | `CLERK_JWKS_URL` | `<CLERK_ISSUER>/.well-known/jwks.json` |

   Common optional variables:

   | Variable | Purpose |
   | --- | --- |
   | `PORT` / `SERVER_ADDR` | Listen port (default `3001` on `0.0.0.0`) or explicit `host:port` |
   | `ALLOWED_ORIGINS` | Comma-separated CORS origins (default `https://vabotham.com`; set localhost origins explicitly for local development) |
   | `TRUST_PROXY_HOPS` | `0` direct, `1` behind one reverse proxy, `2` behind CDN + reverse proxy (`0`–`10`; invalid values fail startup) |
   | `MAX_BODY_BYTES` | Default `256 KiB` (`16384`–`10485760`; invalid values fail startup) |
   | `CLERK_AUDIENCE` / `CLERK_AZP` | Optional expected JWT `aud`/`azp` claims (only when sharing a Clerk instance across apps; Desktop PKCE tokens omit them) |
   | `CLERK_SECRET_KEY` | Enables full Clerk user deletion during `DELETE /me` |
   | `METRICS_TOKEN` | Enables `GET /metrics` for monitoring scrapers (`404` when unset) |
   | `ALERT_WEBHOOK_URL` | Optional alert webhook (generic JSON, ntfy, Slack, Discord, Telegram) |

   For existing deployments: ensure non-local `DATABASE_URL` uses secure TLS (`sslmode=require`/`verify-ca`/`verify-full`) and `MAX_BODY_BYTES`/`TRUST_PROXY_HOPS` are in range; invalid config fails startup. When deploying behind a CDN + inner reverse proxy, configure `trusted_proxies` on the inner proxy to match `TRUST_PROXY_HOPS`.

2. Run with Gradle:

   ```bash
   ./gradlew :server:installDist --no-daemon
   ./server/build/install/server/bin/server
   ```

   Or build and run with Docker:

   ```bash
   docker build -f server/Dockerfile -t vabotham-server .
   docker run --rm --env-file server/.env -p 3001:3001 vabotham-server
   ```

3. Verify:

   ```bash
   curl http://127.0.0.1:3001/health
   # {"status":"ok"}
   ```

4. Optional backups: [`tools/backup/`](tools/backup/README.md) contains an encrypted `pg_dump` → S3-compatible bucket backup container plus restore and verification scripts.

Note: With `REDIS_URL` unset, `EventHub` (SSE) and in-memory rate limits run single-replica; set `REDIS_URL` + `REDIS_IP_HMAC_SECRET` for shared multi-node rate limits, SSE Pub/Sub fanout, and alert dedupe (see `server/.env.example`). Optional weekly retention cleanup runs outside web replicas via `--purge-deleted`.

---

## Building from Source

### Toolchain
- **JDK 25 LTS** (Gradle daemon, server, desktop JVM target 21; Android JVM target 17)
- **Kotlin 2.5.0** · **Gradle 9.9.4** · **Compose Multiplatform 1.13.0** · **Ktor 3.6.3**
- **Android SDK** platform `android-37.2` at `$ANDROID_HOME` (required for Android builds/tests)

### Repository Structure
| Path | Purpose |
| --- | --- |
| `core/` | Shared KMP domain models, DTOs, UUIDv7, UTC time, LexoRank, Markdown editing helpers/validation |
| `shared/` | Shared Compose Multiplatform UI, client state (`BoardController`), offline cache, 9-locale resources |
| `app/desktopApp/` | Windows & Linux Desktop entry point (`Compose Desktop`, tray, Windows Credential Manager / `libsecret`, desktop notifications, MSI/EXE & Linux packaging) |
| `app/androidApp/` | Android entry point (`Clerk AuthView`, `AlarmManager`, `FocusTimerService`, Glance widget) |
| `app/webApp/` | Kotlin/Wasm Web App entry point (`vabotham.com/app/`) |
| `server/` | Ktor Netty backend, Flyway PostgreSQL migrations, Clerk JWKS verifier, SSE `EventHub` |
| `web/` | Static homepage & legal pages (`web/site/`) & Caddy deployment config (`web/Dockerfile`, `web/Caddyfile`) |
| `packaging/` | Windows MSI/EXE documentation and license page, Arch Linux `PKGBUILD`, and Linux `.desktop`/tray documentation |
| `tools/` | i18n parity check, contract parity harness, OSV security scan, web/cutover scripts |

### Run Tests & Checks

```bash
# Translation key/plural parity across all 9 locales
python3 tools/parity/i18n_parity.py

# Static marketing & legal page checks
python3 tools/dev/check_site.py

# Unit & integration tests (server uses embedded PostgreSQL)
./gradlew :core:jvmTest :shared:desktopTest :server:test --no-daemon --console=plain
./gradlew :app:androidApp:testDebugUnitTest :app:androidApp:lintDebug --no-daemon --console=plain
```

### Build Client Apps

Client builds require explicit public endpoints (`DEV-C1` — no hardcoded production keys in source):

- **Windows & Linux Desktop** (baked into `DesktopBuildConfig` at build time per `DEV-C1`; runtime env or `%APPDATA%\VaboTham\config.env` on Windows / `~/.config/vabotham/config.env` on Linux overrides remain optional):

  ```bash
  export VABOTHAM_SERVER_URL=https://your-api.example
  export CLERK_ISSUER=https://YOUR_CLERK_DOMAIN.clerk.accounts.dev
  export CLERK_CLIENT_ID=YOUR_CLERK_OAUTH_CLIENT_ID

  # Linux app image
  ./gradlew :app:desktopApp:createDistributable --no-daemon --console=plain

  # On Windows (Git Bash) build the app image plus MSI and EXE installers
  ./gradlew :app:desktopApp:createDistributable :app:desktopApp:packageMsi :app:desktopApp:packageExe --no-daemon --console=plain
  ```

  See [`packaging/windows/README.md`](packaging/windows/README.md) and [`packaging/linux/README.md`](packaging/linux/README.md) for installer details, config overrides, packaging, and keyring specifics. Windows MSI/EXE packages are built on Windows, including the `windows-2025` CI job; Linux development machines can build the Linux app image and run cross-platform tests.

- **Android:**

  ```bash
  VABOTHAM_CLERK_PUBLISHABLE_KEY=pk_test_... \
  VABOTHAM_API_BASE_URL=https://your-api.example \
  VABOTHAM_ACCOUNT_PORTAL_URL=https://your-accounts.example \
  ./gradlew :app:androidApp:assembleDebug --no-daemon --console=plain
  ```

  Set `VABOTHAM_REQUIRE_PROD=true` (automatic for `assembleRelease`) to enforce `https://` URLs and a `pk_live_` Clerk key.

- **Web App (Kotlin/Wasm):**

  ```bash
  VABOTHAM_CLERK_PUBLISHABLE_KEY=pk_test_... \
  VABOTHAM_API_BASE_URL=https://your-api.example \
  VABOTHAM_ACCOUNT_PORTAL_URL=https://your-accounts.example \
  ./tools/dev/build-webapp.sh
  ```

---

## Contributing & Docs

- See [`CONTRIBUTING.md`](CONTRIBUTING.md) for PR expectations, [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md), and local quality gates.
- Questions, ideas, and self-hosting help: [GitHub Discussions](https://github.com/vabotham/VaboTham/discussions) · Security reports: [`SECURITY.md`](SECURITY.md) · Support: [`SUPPORT.md`](SUPPORT.md).
- Detailed architecture, feature contracts, and engineering rules live in [`.llm/AGENTS.md`](.llm/AGENTS.md), [`.llm/FEATURE.md`](.llm/FEATURE.md), [`.llm/ARCH.md`](.llm/ARCH.md), and [`.llm/DEV.md`](.llm/DEV.md). Repeatable agent workflows and checks live in [`.agents/skills/`](.agents/skills/).
- Contract parity, OSV CVE scanning, and generic deployment/verification helpers live under `tools/parity/`, `tools/security/`, and `tools/cutover/`.

## Known Limitations

- **Windows platform scope:** Windows 11 x64 is supported; Windows 10 22H2 is best-effort. Windows ARM64 and macOS builds are not currently available.
- **Windows signing:** Windows installers are not yet Authenticode-signed. Verify `SHA256SUMS.txt` with the minisign public key (and optionally the GitHub build provenance attestation) before running an installer.
- **CodeQL:** GitHub CodeQL is disabled for this repository because its Java/Kotlin extractor does not yet support Kotlin 2.5.0; CI still runs the OSV dependency CVE scan, contract parity tests, and the Gradle/Android/Web quality checks.

## License

VaboTham is licensed under **AGPL-3.0-or-later**. See [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE) for the Android SDK/Play Services linking permission and third-party notices.
