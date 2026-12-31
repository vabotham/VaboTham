#!/usr/bin/env bash
# Verify the minimum VaboTham schema contract after restoring a backup.
set -euo pipefail

die() {
  printf '[verify] ERROR: %s\n' "$*" >&2
  exit 1
}

RESTORE_DATABASE_URL="${1:-${RESTORE_DATABASE_URL:-}}"
[[ -n "$RESTORE_DATABASE_URL" ]] || die "RESTORE_DATABASE_URL is required"

command -v psql >/dev/null 2>&1 || die "required command not found: psql"

query() {
  psql \
    --dbname "$RESTORE_DATABASE_URL" \
    --no-psqlrc \
    --tuples-only \
    --no-align \
    --set=ON_ERROR_STOP=1 \
    --command "$1"
}

trim() {
  local value="$1"
  printf '%s' "${value//[$'\r\n\t ']/}"
}

table_count="$(trim "$(query "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name IN ('boards','lanes','cards','checklist_items','tags','card_tags','reminders','focus_sessions','export_requests','flyway_schema_history');")")"
[[ "$table_count" =~ ^[0-9]+$ ]] || die "could not inspect restored tables"
[[ "$table_count" -eq 10 ]] || die "restored database is missing core tables (found ${table_count}/10)"

migrations_success="$(trim "$(query "SELECT count(*) FROM flyway_schema_history WHERE success IS TRUE;")")"
[[ "$migrations_success" =~ ^[0-9]+$ ]] || die "could not inspect flyway_schema_history"
[[ "$migrations_success" -gt 0 ]] || die "flyway_schema_history has no successful migrations"

migrations_failed="$(trim "$(query "SELECT count(*) FROM flyway_schema_history WHERE success IS NOT TRUE;")")"
[[ "$migrations_failed" == "0" ]] || die "flyway_schema_history contains failed migrations (${migrations_failed})"

latest_migration="$(trim "$(query "SELECT version FROM flyway_schema_history WHERE success IS TRUE ORDER BY installed_rank DESC LIMIT 1;")")"
printf '[verify] RESTORE CHECK OK: tables=10 flyway_latest=%s\n' "$latest_migration"
