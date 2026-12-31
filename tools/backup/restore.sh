#!/usr/bin/env bash
# Decrypt an encrypted VaboTham PostgreSQL dump and restore it into a fresh
# target database. Operator/restore-drill tool; never run against production.
set -euo pipefail
umask 077

log() {
  printf '[restore] %s\n' "$*" >&2
}

die() {
  printf '[restore] ERROR: %s\n' "$*" >&2
  exit 1
}

require_env() {
  local name="$1"
  [[ -n "${!name:-}" ]] || die "required environment variable $name is not set"
}

if [[ $# -ne 1 ]]; then
  printf 'Usage: AGE_IDENTITY_FILE=... RESTORE_DATABASE_URL=... %s <backup.dump.age>\n' "$0" >&2
  exit 2
fi

backup_file="$1"
require_env AGE_IDENTITY_FILE
require_env RESTORE_DATABASE_URL

[[ -f "$backup_file" && -s "$backup_file" ]] || die "backup file is missing or empty: $backup_file"
[[ -f "$AGE_IDENTITY_FILE" && -r "$AGE_IDENTITY_FILE" ]] || die "age identity file is missing or unreadable: $AGE_IDENTITY_FILE"

for cmd in age pg_restore psql; do
  command -v "$cmd" >/dev/null 2>&1 || die "required command not found: $cmd"
done

tmpdir="$(mktemp -d "${TMPDIR:-/tmp}/vabotham-restore.XXXXXX")"
cleanup() {
  rm -rf "$tmpdir"
}
trap cleanup EXIT INT TERM

decrypted_file="$tmpdir/restore.dump"

log "decrypting backup"
age --decrypt --identity "$AGE_IDENTITY_FILE" --output "$decrypted_file" "$backup_file"
[[ -s "$decrypted_file" ]] || die "decrypted dump is empty"

log "validating archive"
pg_restore --list "$decrypted_file" >/dev/null || die "decrypted backup is not a readable PostgreSQL archive"

if [[ "${RESTORE_ALLOW_NON_EMPTY:-0}" != "1" ]]; then
  existing_tables="$(psql \
    --dbname "$RESTORE_DATABASE_URL" \
    --no-psqlrc \
    --tuples-only \
    --no-align \
    --set=ON_ERROR_STOP=1 \
    --command "SELECT count(*) FROM pg_catalog.pg_tables WHERE schemaname NOT IN ('pg_catalog', 'information_schema');")"
  existing_tables="${existing_tables//[$'\r\n\t ']/}"
  [[ "$existing_tables" =~ ^[0-9]+$ ]] || die "could not inspect target database"
  [[ "$existing_tables" -eq 0 ]] || die "target database is not empty (${existing_tables} tables); use a fresh database or set RESTORE_ALLOW_NON_EMPTY=1"
fi

log "restoring into target database"
pg_restore \
  --no-owner \
  --no-privileges \
  --exit-on-error \
  --single-transaction \
  --dbname "$RESTORE_DATABASE_URL" \
  "$decrypted_file"

log "restore completed"
