#!/usr/bin/env bash
# Dump the VaboTham PostgreSQL database, encrypt it with age, and upload it to
# an S3-compatible private bucket. Intended to run as a short-lived cron job.
set -euo pipefail
umask 077

start_ms="$(date +%s%3N)"
summary_emitted=0

json_escape() {
  local s="$1"
  s="${s//\\/\\\\}"
  s="${s//\"/\\\"}"
  s="${s//$'\n'/ }"
  s="${s//$'\r'/ }"
  s="${s//$'\t'/ }"
  printf '%s' "$s"
}

send_alert() {
  local message="$1"
  [[ -n "${ALERT_WEBHOOK_URL:-}" ]] || return 0
  if ! command -v curl >/dev/null 2>&1; then
    printf '[backup] alert webhook skipped: curl not found\n' >&2
    return 0
  fi
  local escaped payload content_type
  escaped="$(json_escape "$message")"
  content_type="application/json"
  case "$ALERT_WEBHOOK_URL" in
    *ntfy*)
      content_type="text/plain; charset=utf-8"
      payload="VaboTham backup failed: $message"
      ;;
    *hooks.slack.com*)
      payload="$(printf '{"text":"VaboTham backup failed: %s"}' "$escaped")"
      ;;
    *discord.com*|*discordapp.com*)
      payload="$(printf '{"content":"VaboTham backup failed: %s"}' "$escaped")"
      ;;
    *)
      payload="$(printf '{"source":"vabotham-backup","severity":"error","fingerprint":"vabotham_backup_cron_failed","message":"VaboTham backup failed: %s"}' "$escaped")"
      ;;
  esac
  if ! curl --fail --silent --show-error --max-time 5 \
    -H "Content-Type: $content_type" \
    -H "Title: VaboTham backup failed" \
    -H "Priority: high" \
    --data-binary "$payload" --url "$ALERT_WEBHOOK_URL" >/dev/null 2>&1; then
    printf '[backup] alert webhook delivery failed\n' >&2
  fi
}

emit_summary_error() {
  local msg="$1"
  local now_ms duration_ms
  if [[ "$summary_emitted" -eq 1 ]]; then
    return
  fi
  summary_emitted=1
  now_ms="$(date +%s%3N)"
  duration_ms=$((now_ms - start_ms))
  printf '{"level":"error","kind":"backup_summary","status":"error","duration_ms":%s,"error":"%s"}\n' \
    "$duration_ms" "$(json_escape "$msg")" >&2
  send_alert "$msg"
}

log() {
  printf '[backup] %s\n' "$*" >&2
}

die() {
  printf '[backup] ERROR: %s\n' "$*" >&2
  emit_summary_error "$*"
  exit 1
}

require_env() {
  local name="$1"
  [[ -n "${!name:-}" ]] || die "required environment variable $name is not set"
}

for name in \
  DATABASE_URL \
  S3_BUCKET \
  S3_ENDPOINT \
  S3_PREFIX \
  AWS_ACCESS_KEY_ID \
  AWS_SECRET_ACCESS_KEY \
  AWS_DEFAULT_REGION \
  BACKUP_AGE_RECIPIENT; do
  require_env "$name"
done

[[ "$BACKUP_AGE_RECIPIENT" == age1* ]] || die "BACKUP_AGE_RECIPIENT must be an age public key starting with age1"
[[ "$S3_ENDPOINT" == http://* || "$S3_ENDPOINT" == https://* ]] || die "S3_ENDPOINT must start with http:// or https://"

S3_ENDPOINT="${S3_ENDPOINT%/}"
S3_PREFIX="${S3_PREFIX#/}"
S3_PREFIX="${S3_PREFIX%/}"
[[ -n "$S3_PREFIX" ]] || die "S3_PREFIX must not be empty"

S3_FORCE_PATH_STYLE="${S3_FORCE_PATH_STYLE:-false}"
[[ "$S3_FORCE_PATH_STYLE" == true || "$S3_FORCE_PATH_STYLE" == false ]] || die "S3_FORCE_PATH_STYLE must be 'true' or 'false'"

for cmd in pg_dump age rclone; do
  command -v "$cmd" >/dev/null 2>&1 || die "required command not found: $cmd"
done

export RCLONE_CONFIG_VABOTHAM_TYPE=s3
export RCLONE_CONFIG_VABOTHAM_PROVIDER=Other
export RCLONE_CONFIG_VABOTHAM_ENV_AUTH=false
export RCLONE_CONFIG_VABOTHAM_ACCESS_KEY_ID="$AWS_ACCESS_KEY_ID"
export RCLONE_CONFIG_VABOTHAM_SECRET_ACCESS_KEY="$AWS_SECRET_ACCESS_KEY"
export RCLONE_CONFIG_VABOTHAM_ENDPOINT="$S3_ENDPOINT"
export RCLONE_CONFIG_VABOTHAM_REGION="$AWS_DEFAULT_REGION"
export RCLONE_CONFIG_VABOTHAM_FORCE_PATH_STYLE="$S3_FORCE_PATH_STYLE"

timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
year="${timestamp:0:4}"
month="${timestamp:4:2}"
day="${timestamp:6:2}"
filename="vabotham-${timestamp}.dump.age"
object_key="${S3_PREFIX}/${year}/${month}/${day}/${filename}"

tmpdir=""
cleanup() {
  local rc=$?
  if [[ -n "$tmpdir" ]]; then
    rm -rf "$tmpdir"
  fi
  if [[ "$rc" -ne 0 && "$summary_emitted" -eq 0 ]]; then
    emit_summary_error "backup aborted with exit code ${rc}"
  fi
}
trap cleanup EXIT INT TERM

tmpdir="$(mktemp -d "${TMPDIR:-/tmp}/vabotham-backup.XXXXXX")"

dump_file="$tmpdir/$filename"

log "dumping database and encrypting archive"
pg_dump \
  --format=custom \
  --compress=6 \
  --no-owner \
  --no-privileges \
  --no-tablespaces \
  --lock-wait-timeout=60s \
  "$DATABASE_URL" \
  | age --recipient "$BACKUP_AGE_RECIPIENT" --output "$dump_file"

[[ -s "$dump_file" ]] || die "encrypted dump is empty"
local_size="$(wc -c < "$dump_file" | tr -d ' ')"
[[ "$local_size" =~ ^[0-9]+$ && "$local_size" -gt 0 ]] || die "could not determine encrypted dump size"
log "encrypted dump ready (${local_size} bytes)"

log "uploading $object_key"
rclone copyto --s3-no-check-bucket "$dump_file" "vabotham:${S3_BUCKET}/${object_key}"

remote_listing="$(rclone lsl "vabotham:${S3_BUCKET}/${object_key}")"
remote_size="$(printf '%s\n' "$remote_listing" | awk 'NR == 1 { print $1 }')"
[[ "$remote_size" =~ ^[0-9]+$ ]] || die "could not verify uploaded object"
[[ "$remote_size" -gt 0 ]] || die "uploaded object is empty"
[[ "$remote_size" -eq "$local_size" ]] || die "uploaded object size (${remote_size}) does not match local size (${local_size})"

now_ms="$(date +%s%3N)"
duration_ms=$((now_ms - start_ms))
summary_emitted=1
printf '{"level":"info","kind":"backup_summary","status":"ok","object_key":"%s","size_bytes":%s,"duration_ms":%s}\n' \
  "$(json_escape "$object_key")" "$remote_size" "$duration_ms" >&2
log "backup uploaded (${remote_size} bytes in ${duration_ms} ms)"
printf '%s\n' "$object_key"
