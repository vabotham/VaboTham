# Server Rules (`server/`)

- Load skill `db-contract-parity` plus relevant `.llm/ARCH.md` (§1–§5) and `.llm/DEV.md` (`DEV-S*`, `DEV-D*`, `DEV-K6..K17`); apply root `AGENTS.md` always-on rules.
- Schema: forward-only Flyway migrations in `server/src/main/resources/db/migration/` (`V<N>__...`); preserve `baseline-on-migrate=true` (`baseline-version=5`); never drop live columns/tables unguarded.
- Data/auth/observability: follow `DEV-S3`/`DEV-S7`/`DEV-S8`/`DEV-D1`–`DEV-D6`/`DEV-D10`/`DEV-K9`/`DEV-K17` for parameterized tenant-scoped SQL, UUIDv7/LexoRank, idempotent `POST` creation, transactional writes, post-commit SSE, Clerk JWKS auth, redacted logs, and safe errors.
- Verify with `./gradlew :server:test :server:installDist --no-daemon` and `python3 tools/parity/contract_parity.py` when wire contracts change (`DEV-Q1`).
