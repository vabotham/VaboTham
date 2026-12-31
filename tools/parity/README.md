# VaboTham Contract Parity Harness

Black-box HTTP + SSE contract harness verifying the Ktor backend against a normalized frozen
golden transcript captured before the legacy backend was decommissioned.

## Files

- `contract_parity.py` — self-contained harness (Python 3 stdlib + `openssl` CLI). It generates an
  ephemeral RSA keypair, serves a mock Clerk JWKS endpoint, starts the Ktor server binary with
  fixed environment variables, runs deterministic API/SSE scenarios, normalizes dynamic values
  (UUIDs, user IDs, now-derived timestamps; canonical JSON key ordering), and compares the
  transcript. Runtime assertions also verify expected statuses, exact fixture UTC timestamps,
  rate-limit `Retry-After` presence/range, SSE ordering/no-leak, and error-path security/CORS
  headers.
- `i18n_parity.py` — verifies Compose Multiplatform string/plural resources across all 8
  translated locales (`values-*/strings.xml` + `plurals.xml`) against the English canonical base:
  exact key sets, indexed printf placeholder signatures/types, CLDR plural quantities (including
  base `other`), XML root/validity and nested-markup rejection, directory-set discovery, parity
  with `SupportedLocales` + Android `locales_config.xml`, and starter-template lane glossary parity
  with `StarterTemplateCatalog.kt`. Run `python3 tools/parity/i18n_parity.py` (CI runs it before
  the Gradle build).
- `baseline.json` — normalized golden transcript (163 entries) representing the frozen wire
  contract. The original transcript predates legacy backend decommission; additive
  snapshots for sync revisions, lane prefixes, Focus APIs, telemetry/feedback, and metrics were
  appended and frozen later. Ktor must match it 100%.

## Coverage

- Auth/claims: `/health`, `/me` valid/no-email/missing/opaque/malformed tokens, expired,
  not-yet-valid (`nbf`), wrong issuer, wrong `aud`/`azp` (optional claims configured in harness),
  `alg: none`, unknown `kid` (JWKS refresh), tampered signature, missing/empty `sub`, CORS
  preflight allowed/disallowed, security/cache headers, JSON 404 route errors.
- REST parity: boards (templates, sample cards, pagination, PATCH, detail snapshot,
  archive/restore, archived pagination), lanes (create/patch/reorder/delete modes
  `move_cards_to` and `delete_cards` with cards present/restore), cards (create/edge top, PATCH due
  offset/clear-to-null/archive/tags, move, archive list, delete/restore), checklists
  (create/patch/reorder/delete), tags (create/duplicate 409/list/patch/delete/unlink), reminders
  (create/kind/repeat/tz fallback, list/card-list, snooze/fire/dismiss/repeating advance, delete),
  validation messages, invalid neighbors/cursors/timestamps, tenant isolation 404s, client UUID
  idempotency + `Idempotency-Key` header (200 retry vs 409 foreign owner), quotas (boards 25,
  lanes 30, cards 500, checklists 100, tags 200, existing-id retry 200), rate limits (write
  burst/Retry-After, read isolation, unauth per-IP burst/right-most XFF hop), and body caps
  (global 256 KiB JSON 413; Trello >2 MiB 413).
- Extended contracts: template lane prefix defaults and sample-card emojis, lane prefix
  create/patch validation, `sync_rev` and `GET /boards/{id}/changes?since=`, Focus session
  idempotent create/local-day stats/history/delete, valid `POST /telemetry/errors` and
  `POST /feedback` intake, and `METRICS_TOKEN`-gated `GET /metrics`. Additional invalid-request coverage
  lives in `RestApiIntegrationTest`. Extended SSE invalidate fields (`entity_id`, `op`, `rev`)
  are captured in the SSE transcript snapshots.
- Trello import: wrapped + raw root exports, labels/color suffixes/dedup, closed lists/cards,
  archived toggle, Done lane detection, ordering, UTF-8 3/4-byte truncation, due dates/reminders,
  idempotent retry/foreign conflict, validation/quota errors, 415/empty/malformed body handling.
- SSE: response headers, `: connected` handshake, `event: invalidate` payload shape,
  two-user isolation, post-commit delivery, deterministic rollback suppression + post-rollback DB
  state check, SSE per-user rate limit (5 burst, 6th connection 429). Queue-overflow `resync`,
  8-stream eviction, keepalive ping, and disconnect cleanup are covered by embedded unit tests
  (`EventHubTest`) because they are impractical to trigger deterministically through black-box
  rate-limited writes.

## Local usage

Use a disposable PostgreSQL 18 database (the harness writes test rows under unique user IDs).

```bash
./gradlew :server:installDist
python3 tools/parity/contract_parity.py \
  --server-bin server/build/install/server/bin/server \
  --db-url postgresql://postgres@127.0.0.1:5432/parity \
  --baseline tools/parity/baseline.json
```

On a fresh database, Flyway applies `V1–V22`; on an existing pre-Flyway database, Flyway
baselines at `V5` (`baseline-on-migrate=true`) and preserves existing data. The harness sets
optional `CLERK_AUDIENCE`/`CLERK_AZP` and `TRUST_PROXY_HOPS=1` identically for each run.

CI runs the Ktor vs frozen golden-baseline parity job against a `postgres:18` service container.

## Normalization / explained differences

- UUIDs, test user IDs, and now-derived timestamps (`created_at`, `updated_at`, `deleted_at`,
  `fired_at`, `dismissed_at`) are normalized; deterministic fixture timestamps (`due_at`,
  `trigger_at`, `snoozed_until`, etc.) are compared exactly and asserted in scenarios. JSON objects
  are compared with sorted keys while preserving explicit `null` fields.
- **Additive hardening:** the frozen golden transcript predates additive security/CORS/cache
  headers on filter-short-circuited 401/413/429, OPTIONS 204, and custom 404 route errors. Those
  headers are ignored in the shared transcript for those responses, and explicit assertions verify
  Ktor always emits them.
- **204 content-type:** the golden transcript records a default content-type on bodyless 204
  responses; content-type is ignored on 204 responses.
- **Retry-After:** bucket refill timing can change the exact seconds; scenarios assert the header
  is present and within 1–120 seconds, and the transcript stores `<retry-after>`.
- **Focus stats today & current-year heatmap:** `summary.today_seconds` and current-year
  heatmap summary fields (`heatmap_days`, `available_years`, `active_days`, `current_streak_days`,
  `max_streak_days`, `total_sessions`) depend on the current date/year (`now`) and are normalized
  to `<dynamic:*>` placeholders in the transcript; `scenario_extended` asserts `heatmap_year=2026`
  counts/buckets and `days`/`boards`/`hourly_seconds`/`outcomes` stay exact.
- **Strict JSON Content-Type:** Ktor enforces `application/json` (415) for required JSON bodies;
  the frozen baseline records route-specific 400s where a missing/invalid JSON content-type was
  not rejected at the edge. Import route 415/empty/malformed behavior matches and is covered.
- **Oversized Trello import >2 MiB:** Ktor returns the JSON `payload_too_large` envelope with the
  2 MiB cap; the harness asserts status 413 and the envelope. Global >256 KiB responses are
  compared in the transcript.
- Rate-limit scenarios loop until the first 429 (then record that normalized response) so refill
  timing cannot cause flaky diffs; SSE rate-limit uses a short read timeout so a missing 429 fails
  fast instead of blocking on a live stream.
