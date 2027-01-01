# Server Verification & Cutover Runbook

The backend is the **Ktor JVM** service paired with **PostgreSQL 18**. This guide documents generic container deployment settings, pre-deploy verification gates, and smoke verification.

## 1. Pre-deploy verification (local/CI)

Run before any backend deploy:

```bash
./gradlew :core:jvmTest :shared:desktopTest :server:test :server:installDist \
  :app:androidApp:assembleDebug :app:desktopApp:createDistributable

# Contract parity vs frozen golden transcript (fresh or existing PostgreSQL 18)
python3 tools/parity/contract_parity.py \
  --server-bin server/build/install/server/bin/server \
  --db-url postgresql://postgres@127.0.0.1:5432/parity \
  --baseline tools/parity/baseline.json

# Dependency CVE gate (resolved graph incl. BOM/transitives/plugins)
./gradlew dumpResolvedDependencies --no-daemon --console=plain
python3 tools/security/osv_scan.py --resolved-deps build/resolved-dependencies.txt
```

Expected green gates:
- Contract parity: `PARITY OK` (all normalized entries match `tools/parity/baseline.json`).
- Flyway fresh + existing-schema baseline tests (`MigrationIntegrationTest`) pass; existing pre-Flyway schema is baselined at `V5` (`baseline-on-migrate=true`, `baseline-version=5`) with data preserved.
- OSV scan clean for all resolved Maven dependencies.
- Docker job builds `server/Dockerfile`.

## 2. Generic container configuration

- Build from **Dockerfile path** `server/Dockerfile` with **context = repo root** (builds `:server:installDist` on `eclipse-temurin:25-jdk` and runs on `eclipse-temurin:25-jre` as non-root UID 10001 on `$PORT`).
- Required env: `DATABASE_URL` (non-local hosts require `sslmode=require`/`verify-ca`/`verify-full`), `CLERK_ISSUER`, `CLERK_JWKS_URL`.
- See [`server/.env.example`](../../server/.env.example) for optional settings (`CLERK_SECRET_KEY`, `ALLOWED_ORIGINS`, `MAX_BODY_BYTES`, `TRUST_PROXY_HOPS`, `SERVER_ADDR`, `PORT`, `DB_POOL_SIZE`, `MIGRATE_ON_STARTUP`, `INSTANCE_ID`, `REDIS_URL`, `REDIS_CLUSTER`, `REDIS_IP_HMAC_SECRET`, `REDIS_FAIL_OPEN`, `PURGE_RETENTION_DAYS`, `METRICS_TOKEN`, `ALERT_WEBHOOK_URL`).
- Keep 1 replica when `REDIS_URL` is unset, or scale horizontally when `REDIS_URL` (+ `REDIS_CLUSTER=true` when using Cluster Mode) and `REDIS_IP_HMAC_SECRET` are configured. Healthcheck `/health` (`$PORT`, default `3001`).
- `--purge-deleted` uses the configured Valkey backplane when `REDIS_URL` is set so it can broadcast `close_user` stream closures/tombstones; an unreachable Valkey fails loudly like server startup.
- Optional encrypted PostgreSQL backups: see [`tools/backup/README.md`](../backup/README.md) for the `pg_dump` → `age` → S3-compatible bucket cron container and restore drill scripts.

## 3. Deploy and verify

1. Start `server/Dockerfile` on your container host (run `--migrate-only` first if `MIGRATE_ON_STARTUP=false`).
2. Confirm startup logs show:
   - `Ktor server started on 0.0.0.0:<port>`
   - Flyway `Successfully baselined schema with version: 5` (existing pre-Flyway DB), then `V6–V23` applied, or migrations `V1..V23` applied (fresh DB)
   - No `Config error` / `Database startup error`
3. Verify health and smoke:

```bash
curl -sf https://your-api.example/health
# {"status":"ok"}

python3 tools/cutover/smoke.py \
  --base-url https://your-api.example \
  --origin https://your-web.example
# Optional authenticated checks (token read from env, never printed):
VABOTHAM_SMOKE_TOKEN='<Clerk bearer token>' python3 tools/cutover/smoke.py \
  --base-url https://your-api.example \
  --origin https://your-web.example
```

## 4. Monitoring & troubleshooting

- Monitor structured JSON logs (secrets redacted), HTTP 5xx rate, latency, DB pool, JVM memory, and SSE connection count.
- Known intentional hardening differences vs the frozen golden transcript (see `tools/parity/README.md`): strict `application/json` Content-Type (`415`) for required JSON bodies, additive security/CORS/cache headers on all responses including short-circuited auth/rate-limit/413/404 errors, and a JSON `payload_too_large` envelope for >2 MiB Trello imports.

## 5. Post-deploy checklist

- [ ] `GET /health` returns `{"status":"ok"}` with security headers.
- [ ] Unauthenticated `/me` returns 401 JSON envelope; CORS allowlist behaves for configured origin(s).
- [ ] Authenticated `/me` and `/boards` return 200; existing boards/cards data preserved.
