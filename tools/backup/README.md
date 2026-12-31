# PostgreSQL Backup & Restore

Standalone backup tooling for VaboTham's PostgreSQL 18 database. A short-lived cron service or container can run `backup.sh`; restores are operator-run from an encrypted backup with an offline private key.

## Files

| File | Purpose |
| --- | --- |
| `Dockerfile` | PostgreSQL 18 client image with `age` (`v1.4.0`, supports `age1pq1...` and `age1...`) and `rclone` |
| `backup.sh` | `pg_dump` → `age` encrypt → private S3-compatible bucket upload + JSON `backup_summary` log + optional failure alert webhook |
| `restore.sh` | Operator decrypt → `pg_restore` into a fresh database |
| `verify-restore.sh` | Checks core tables and Flyway migration history after restore |
| `test-backup-restore.sh` | End-to-end CI/local backup + restore integration test |
| `.env.example` | Required environment variable names and placeholders |

## Encryption keys (operator setup)

Generate an `age` key pair once on a trusted machine (install the `age` CLI, or run `age-keygen` inside the built backup image):

```bash
mkdir -p ~/.config/vabotham
age-keygen -o ~/.config/vabotham/backup.agekey
chmod 600 ~/.config/vabotham/backup.agekey
```

If you do not have `age` installed locally, after building the image run:

```bash
docker run --rm -v "$HOME/.config/vabotham:/keys" --entrypoint age-keygen vabotham-backup -o /keys/backup.agekey
```

- Copy the **public key** (`age1...`) into `BACKUP_AGE_RECIPIENT` on the backup cron service.
- Keep the **private key** offline/password manager; never put it in the server, cron container, repo, or bucket.
- Back up the private key safely: losing it makes existing backups unrecoverable.

## Backup run

Required environment variables:

- `DATABASE_URL` — PostgreSQL connection URL (use the host's private/internal URL where available).
- `S3_BUCKET`, `S3_ENDPOINT`, `S3_PREFIX` — private S3-compatible bucket; `S3_FORCE_PATH_STYLE=true` for path-style endpoints (e.g. MinIO), `false` for virtual-hosted buckets.
- `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_DEFAULT_REGION` — bucket credentials/region.
- `BACKUP_AGE_RECIPIENT` — age public key starting with `age1`.
- Optional: `ALERT_WEBHOOK_URL` — failure alert webhook (generic JSON, Slack/Discord, or ntfy); failures also emit the `backup_summary` JSON log and exit non-zero.

Build and run:

```bash
docker build -f tools/backup/Dockerfile -t vabotham-backup .
docker run --rm --env-file .env vabotham-backup
```

The container needs `DATABASE_URL`, bucket credentials, and `BACKUP_AGE_RECIPIENT`; use the private/internal database URL where available.

The script exits non-zero on any failure and prints only the uploaded object key on stdout, e.g.:

```text
postgres/2026/12/31/vabotham-20261231T030000Z.dump.age
```

## Scheduling

Run as a cron service (for example, daily):

```cron
0 3 * * *
```

The process must exit immediately after the upload so the next scheduled run is not skipped. Use a private bucket with a lifecycle rule for retention (for example, delete objects older than 30 days).

## Restore drill

Start a **fresh, empty PostgreSQL 18 database** for the target. Download the latest encrypted object using read-only bucket credentials, then:

```bash
export AGE_IDENTITY_FILE="$HOME/.config/vabotham/backup.agekey"
export RESTORE_DATABASE_URL="postgresql://USER:PASSWORD@FRESH_HOST:5432/FRESH_DB?sslmode=require"

tools/backup/restore.sh /path/to/vabotham-YYYYMMDDTHHMMSSZ.dump.age
tools/backup/verify-restore.sh
```

`restore.sh` refuses to restore into a database that already has tables unless `RESTORE_ALLOW_NON_EMPTY=1` is set. Always verify the restored database with the server's `--migrate-only` mode and application smoke checks before switching production.

## CI verification

`test-backup-restore.sh` runs the real pipeline against PostgreSQL 18 + S3Mock:

1. runs migrations and inserts a probe row;
2. executes the real backup container with an ephemeral test `age` key;
3. proves the uploaded object is ciphertext and the wrong key fails;
4. downloads, decrypts, restores into a fresh PG18 database;
5. runs `verify-restore.sh`, checks the probe row, and runs `server --migrate-only` against the restored DB.

The production private key is never available in CI or the backup container; production restore drills use the offline key manually.
