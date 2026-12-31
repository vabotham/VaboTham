# VaboTham — `.llm/` Index & Maintenance Reference

| Field | Value |
| --- | --- |
| Role | • Deep index, `.llm/` section map, directory boundaries, and doc-maintenance rules (start sessions at root [`AGENTS.md`](../AGENTS.md); load this file only when checking boundaries, section anchors, or updating `.llm/` docs) |
| Reference Docs | • [FEATURE.md](FEATURE.md) (features, UX & design tokens)<br>• [ARCH.md](ARCH.md) (architecture, schema, API & limits)<br>• [DEV.md](DEV.md) (engineering rules & gates) |
| Skills & Bridges | • Repo skills: [`.agents/skills/`](../.agents/skills/) (Claude symlink [`.claude/skills`](../.claude/skills))<br>• Bridges: [`CLAUDE.md`](../CLAUDE.md), [`.gemini/settings.json`](../.gemini/settings.json) |
| Status | • Shipped contracts maintained in `FEATURE.md`, `ARCH.md`, and `DEV.md` |
| Last updated | `2026-12-31` |

## 1. Document Section Map (Read Specific Sections Only)

| File | Sections | Purpose |
| --- | --- | --- |
| `FEATURE.md` | • `§1.1` Auth/Onboarding<br>• `§1.2–§1.4` Boards/Lanes/Cards<br>• `§1.5` Reminders/Focus<br>• `§1.6–§1.8` Sync/i18n/Settings/Web<br>• `§2–§6` Brand/Colors/Tokens/Motion/Icons<br>• `§7–§9` Copy/Notifications/Glossary | • Single source of truth for product UX contracts & design tokens (do not duplicate in `ARCH.md`/`DEV.md`/skills) |
| `ARCH.md` | • `§1` Architecture diagram<br>• `§2` Runtime flows<br>• `§3` Schema snapshot<br>• `§4` REST/SSE surface<br>• `§5–§7` Limits, Stack, Config surfaces | • System topology, schema, API surface, quotas, and config env vars |
| `DEV.md` | • `§1` Timezone (`DEV-T*`)<br>• `§2` Security (`DEV-S*`)<br>• `§3` DB/Sync (`DEV-D*`)<br>• `§4` KMP/Compose (`DEV-K6..18`)<br>• `§5` UX/DRY/KISS/Reuse/Icons (`DEV-UX*`,`DEV-C1`,`DEV-K1..5`,`DEV-ICON1`)<br>• `§6` Quality/Docs/Git (`DEV-Q*`,`DEV-DOC*`,`DEV-G1`) | • Prescriptive engineering rules & gates |

## 2. Code Directory Boundaries

| Path | Allowed | Forbidden |
| --- | --- | --- |
| `core/` | • KMP domain/contracts, `kotlinx.serialization` DTOs, validation rules<br>• UUIDv7, UTC time, LexoRank, Markdown parser, error envelopes, SSE/Focus/telemetry DTOs<br>• Common tests | • Server/UI-only dependencies<br>• Platform I/O in `commonMain` |
| `server/` | • Ktor JVM backend, Clerk RS256 JWKS auth, edge limits/CORS, REST + SSE<br>• Forward Flyway Postgres 18 migrations (`V1__`..`V<N>__`; baseline V5)<br>• Structured redacted logs, metrics (`METRICS_TOKEN`), parity integration tests | • Client UI dependencies<br>• Unauthenticated data routes (except `/health`)<br>• Secrets or raw SQL/stack leakage |
| `shared/` + `app/` | • Shared Compose UI/client code + Linux, Android, `wasmJs` entry points<br>• Platform integrations (Clerk, keyring, notifications, Focus timer, links)<br>• Per-user offline cache, diagnostics ring buffer, local rolling logs | • Server Postgres credentials<br>• Duplicate API contracts outside `core/`<br>• iOS/macOS targets |
| `server/.env` | • Gitignored local server secrets (`DATABASE_URL`, Clerk issuer/JWKS) | • Committing secrets or copying into `.llm/` / skills |
| `.llm/` | • Deep reference docs (`DEV-DOC1`) | • `.html`, prose paragraphs, code, secrets, build artifacts |
| `.agents/skills/` | • Concise workflow skills with optional `scripts/` / `references/` | • Hiding always-on safety rules only in optional skills; secrets; duplicated specs |
| `web/` | • Static landing/legal site (`web/site/`, zero Wasm), Caddy config/smoke checks | • Server/Clerk secrets, third-party scripts/fonts, inline scripts/styles, Wasm on marketing pages |

## 3. Maintenance Rules

| Rule | Instruction | Enforcement |
| --- | --- | --- |
| Ownership | • Keep features/tokens in `FEATURE.md`, topology/schema/API in `ARCH.md`, rules in `DEV.md`, workflows in `.agents/skills/`, always-on contract in root `AGENTS.md` | `Strict` |
| Cross-file deduplication | • Root `AGENTS.md` owns always-on contract/safety rules; nested `AGENTS.md` files add only directory-specific deltas or concise pointers to the owning `DEV-*`/`.llm` rules<br>• Do not copy shared rule text or checklists across `AGENTS.md` files or restate another `AGENTS.md` bullet; detailed rules belong in `.llm/` or root `AGENTS.md` | `Strict` |
| Sync & Dates | • Update impacted `.llm/*.md`, skills, and `Last updated` dates in the same PR when behavior, contracts, rules, or scripts change | `Always` |
| Validation | • Run `python3 tools/dev/check_agent_docs.py` + `git diff --check` on docs/skill edits | `Strict` |
| Phase Lifecycle & Split | • Keep public `.llm/` docs scoped to shipped contracts (`FEATURE.md`, `ARCH.md`, `DEV.md`) and generic self-hosting; apply root `AGENTS.md` public/private split to all doc edits | `Strict` |
