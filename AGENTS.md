# VaboTham

Cloud-synced Kanban, repeating reminders, and Focus Timer: KMP + Compose Multiplatform clients (`core/`, `shared/`, `app/androidApp/`, `app/desktopApp/` for Windows & Linux, `app/webApp/`) + Ktor JVM + PostgreSQL 18 + Clerk (`server/`) + static marketing/legal site (`web/site/`).

## Commands
- **i18n & doc checks:** `python3 tools/parity/i18n_parity.py`, `python3 tools/dev/check_site.py`, `python3 tools/dev/check_agent_docs.py`, `python3 tools/dev/check_release_workflow.py`
- **Gradle test/build matrix (`DEV-Q1`):**
  `./gradlew :core:jvmTest :shared:desktopTest :server:test :app:desktopApp:test :app:androidApp:testDebugUnitTest :app:androidApp:lintDebug :app:androidApp:assembleDebug :app:desktopApp:createDistributable :app:webApp:compileKotlinWasmJs :server:installDist --no-daemon --console=plain`
- **Fresh artifacts (`DEV-Q7`):** `./tools/dev/build-client-artifacts.sh` (desktop image, Arch `.pkg.tar.zst`, Android debug APK); Windows MSI/EXE are built in `windows-2025` CI (`packageMsi`/`packageExe`), not on Linux
- **Web bundle (`DEV-Q9`):** `./tools/dev/build-webapp.sh` + `python3 tools/dev/check_webapp.py --require-br`

## Contextual Docs & Skills (Load Only What Applies)
Read only the sections needed for the current task (never preload all of `FEATURE.md` or `DEV.md`). Subdirectory `AGENTS.md` files apply automatically inside `server/`, `app/androidApp/`, `web/`, and `app/webApp/`.

| Task | Load skill / docs |
| --- | --- |
| Any PR-sized implementation or instruction change | Skill `independent-review-loop` (`DEV-Q5`) |
| Code, resource, build, test, or script change | Skill `client-quality-gate` (`DEV-Q1`/`DEV-Q7`); relevant `.llm/DEV.md` rules |
| UI, copy, tokens, or product behavior | Relevant `.llm/FEATURE.md` section (§1.1 Auth, §1.2–1.4 Boards/Lanes/Cards, §1.5 Reminders/Focus, §1.6–1.8 Sync/i18n/Settings/Web, §2–6 Design/Tokens, §7–9 Copy/Glossary) |
| Schema, Flyway, Ktor routes, SSE, or core DTOs | Skill `db-contract-parity`; relevant `.llm/ARCH.md` section (§1–5); `.llm/DEV.md` §1–4 |
| User-facing strings, locales, or legal/privacy site | Skill `i18n-copy-parity`; `.llm/DEV.md` `DEV-Q6` / `DEV-Q8` |
| Clerk auth, OAuth PKCE, JWKS, or Android fingerprints | Clerk plugin / MCP (`DEV-Q4`); `.llm/ARCH.md` §2 & §7 |
| Library or platform API (Compose, Ktor, Gradle, Postgres) | Context7 MCP / official docs plugin first (`DEV-Q3`) |
| Release, version bump, signed package, or tag | Skill `release-preflight` |
| Doc structure or directory boundaries | `.llm/AGENTS.md` (index/boundaries) |

## Always Apply
- **Git workflow (`DEV-G1`):** Never commit or push directly to `main`; use a dedicated sibling worktree (`../VaboTham-<topic>`) branched from latest `origin/main`, verify locally, and open a PR.
- **No secrets or silent fallbacks (`DEV-S6`/`DEV-C1`):** Never commit secrets, passwords, tokens, or `.jks` keystores; never add hardcoded server or Clerk fallback config — fail loudly on missing keys.
- **Public/private split:** Never commit live infra IDs, host instance sizing (e.g. VM shapes or RAM specs), SG/WAF/Cloudflare CIDR tactics, cloud-specific hosting runbooks, costs/budgets, Play signing fingerprints, unfixed findings, or unshipped roadmaps here — keep those exclusively in private operational docs. Keep `VaboTham` docs focused on generic self-hosting, code contracts, and `DEV-Q8` legal pages.
- **Account isolation (`DEV-S4`):** Sign-out or account switch clears in-memory boards/undo, tokens, scheduled alarms/reminders, active/queued Focus state, offline cache, and account-scoped diagnostics.
- **Contract & docs sync (`DEV-UX0`):** Keep production-grade UX and existing `FEAT-*` contracts intact; update `.llm/FEATURE.md`, `.llm/ARCH.md`, `.llm/DEV.md`, or skills in the same PR when behavior, API/schema, rules, or procedures change.
- **Legal sync (`DEV-Q8`):** apply `DEV-Q8` when changing `web/site/`, providers, storage, or data flows — including `/privacy`, `/terms`, `/delete-account`, and `tools/dev/check_site.py` — in the same PR.
- **Play review guard:** Never upload a new Android build to Google Play while a prior Play review is active; GitHub releases and local smoke builds are separate.
- **Context hygiene (`DEV-DOC1`/`DEV-DOC2`):** `.llm/**/*.md` uses headings/tables/diagrams/bullets only (zero prose paragraphs; no `.html`); keep always-on safety rules here (never only in optional skills); follow `.llm/AGENTS.md` §3 for cross-file `AGENTS.md` deduplication.
- **Truthful reporting:** Report only checks, outputs, and artifact paths actually run after the final edit.
