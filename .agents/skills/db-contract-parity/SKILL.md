---
name: db-contract-parity
description: Change VaboTham PostgreSQL schema, Flyway migrations, Ktor REST/SSE routes, or shared DTO contracts safely. Use when editing server DB/API routes, core models, or parity baseline scenarios.
---

# DB & API Contract Parity

1. Read the relevant parts of `.llm/ARCH.md` (schema, REST/SSE surface, limits) and `.llm/DEV.md` `DEV-S*`, `DEV-D*`, `DEV-K*` before editing.
2. Keep wire contracts backward-compatible: no silent field/route changes; additive fields only unless the task explicitly coordinates a contract change and updates `ARCH.md`, clients, tests, and `tools/parity/baseline.json` together.
3. Database rules: forward-only Flyway migrations under `server/src/main/resources/db/migration/` (`V<N>__...`), preserve pre-Flyway baseline compatibility (`baseline-on-migrate=true`, baseline V5), enforce tenant `user_id` scoping, parameterized SQL, idempotency/UUIDv7 rules, and no unguarded destructive drops.
4. Update server tests and shared core validation/serialization tests in the same change; keep strict enums, caps, body-size limits, auth/JWKS, SSE isolation, and redaction intact.
5. Run `client-quality-gate` checks: at minimum `:server:test`, `:core:jvmTest`, relevant `:shared:desktopTest`, and `./gradlew :server:installDist`. When wire responses/SSE change, run `python3 tools/parity/contract_parity.py` against a disposable PostgreSQL 18 DB with the server binary and baseline per `tools/parity/README.md`.
6. Update `.llm/ARCH.md` in the same PR for any schema, route, limit, flow, or config change.

References: `.llm/ARCH.md`, `.llm/DEV.md`, `.llm/AGENTS.md`, `tools/parity/README.md`.
