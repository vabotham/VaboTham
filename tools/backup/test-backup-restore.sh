#!/usr/bin/env bash
# CI/local integration test: real pg_dump -> age -> S3-compatible bucket ->
# download -> age decrypt -> pg_restore into a fresh PG18 database -> verify.
# Requires Docker, PostgreSQL 18 at TEST_SOURCE_DATABASE_URL, and S3Mock at
# S3_ENDPOINT with S3_BUCKET already created. The backup image must already be
# built (BACKUP_IMAGE).
set -euo pipefail
umask 077

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$script_dir/../.." && pwd)"

image="${BACKUP_IMAGE:-vabotham-backup}"
server_bin="${SERVER_BIN:-$repo_root/server/build/install/server/bin/server}"
source_url="${TEST_SOURCE_DATABASE_URL:-postgresql://postgres:postgres@127.0.0.1:5432/source?sslmode=disable}"
restore_url="${TEST_RESTORE_DATABASE_URL:-postgresql://postgres:postgres@127.0.0.1:5432/restore?sslmode=disable}"
s3_endpoint="${S3_ENDPOINT:-http://127.0.0.1:9090}"
s3_bucket="${S3_BUCKET:-backup-test-bucket}"
s3_force_path_style="${S3_FORCE_PATH_STYLE:-true}"
aws_region="${AWS_DEFAULT_REGION:-us-east-1}"
aws_access_key_id="${AWS_ACCESS_KEY_ID:-test-access-key}"
aws_secret_access_key="${AWS_SECRET_ACCESS_KEY:-test-secret-key}"
probe_id="018f9f8a-0000-7000-8000-000000000001"

log() {
  printf '[test] %s\n' "$*" >&2
}

die() {
  printf '[test] ERROR: %s\n' "$*" >&2
  exit 1
}

for cmd in docker awk curl; do
  command -v "$cmd" >/dev/null 2>&1 || die "required command not found: $cmd"
done
[[ -x "$server_bin" ]] || die "server binary not found/executable: $server_bin"
docker image inspect "$image" >/dev/null 2>&1 || die "backup image not found: $image"

tmpdir="$(mktemp -d "${TMPDIR:-/tmp}/vabotham-backup-test.XXXXXX")"
cleanup() {
  rm -rf "$tmpdir"
}
trap cleanup EXIT INT TERM

run_psql() {
  local url="$1"
  shift
  docker run --rm --network host \
    --env PGPASSWORD=postgres \
    postgres:18 \
    psql "$url" --no-psqlrc --set=ON_ERROR_STOP=1 "$@"
}

# Fresh restore database and source migrations + probe row.
run_psql "postgresql://postgres:postgres@127.0.0.1:5432/postgres?sslmode=disable" \
  --command "DROP DATABASE IF EXISTS restore" \
  --command "CREATE DATABASE restore"
run_psql "$source_url" --command "SELECT 1" >/dev/null
DATABASE_URL="$source_url" \
CLERK_ISSUER="https://issuer.test" \
CLERK_JWKS_URL="https://issuer.test/.well-known/jwks.json" \
  "$server_bin" --migrate-only
run_psql "$source_url" \
  --command "INSERT INTO export_requests (id, user_id, requested_at) VALUES ('${probe_id}'::uuid, 'backup_probe', NOW());"

# Generate an ephemeral test age keypair; production private keys never enter CI.
mkdir -p "$tmpdir/keys" "$tmpdir/download"
docker run --rm --user "$(id -u):$(id -g)" \
  --volume "$tmpdir/keys:/keys" \
  --entrypoint age-keygen \
  "$image" -o /keys/backup.agekey >/dev/null
docker run --rm --user "$(id -u):$(id -g)" \
  --volume "$tmpdir/keys:/keys" \
  --entrypoint age-keygen \
  "$image" -o /keys/wrong.agekey >/dev/null
recipient="$(awk '/^# public key: / { print $4 }' "$tmpdir/keys/backup.agekey")"
[[ "$recipient" == age1pq1* ]] || die "expected post-quantum age1pq1 recipient by default (got: $recipient)"
docker run --rm --entrypoint age "$image" --version | grep -q '1\.4\.0' || die "expected age 1.4.0 in backup image"

# Also assert classic X25519 key compatibility (age-keygen -pq=false) on age 1.4.0.
docker run --rm --user "$(id -u):$(id -g)" \
  --volume "$tmpdir/keys:/keys" \
  --entrypoint age-keygen \
  "$image" -pq=false -o /keys/classic.agekey >/dev/null
classic_recipient="$(awk '/^# public key: / { print $4 }' "$tmpdir/keys/classic.agekey")"
[[ "$classic_recipient" == age1* && "$classic_recipient" != age1pq1* ]] || die "unexpected classic recipient format"
echo "classic-ok" | docker run --rm -i --entrypoint age "$image" -r "$classic_recipient" \
  | docker run --rm -i --user "$(id -u):$(id -g)" --volume "$tmpdir/keys:/keys:ro" --entrypoint age "$image" -d -i /keys/classic.agekey \
  | grep -qx "classic-ok" || die "classic X25519 round-trip failed"

# Fail loudly when required configuration is missing.
if docker run --rm --env DATABASE_URL="$source_url" "$image" >/dev/null 2>&1; then
  die "backup.sh should fail when required S3/age environment variables are missing"
fi

# Real backup run.
backup_output="$(docker run --rm --network host \
  --env DATABASE_URL="$source_url" \
  --env S3_ENDPOINT="$s3_endpoint" \
  --env S3_BUCKET="$s3_bucket" \
  --env S3_PREFIX="postgres" \
  --env S3_FORCE_PATH_STYLE="$s3_force_path_style" \
  --env AWS_DEFAULT_REGION="$aws_region" \
  --env AWS_ACCESS_KEY_ID="$aws_access_key_id" \
  --env AWS_SECRET_ACCESS_KEY="$aws_secret_access_key" \
  --env BACKUP_AGE_RECIPIENT="$recipient" \
  "$image")"
object_key="$(printf '%s\n' "$backup_output" | tail -n 1 | tr -d '\r')"
[[ "$object_key" == postgres/*/*/*/vabotham-*.dump.age ]] || die "unexpected object key: $object_key"

# Download ciphertext and prove it contains no plaintext dump.
backup_file="$tmpdir/download/latest.dump.age"
curl --fail --silent --show-error "$s3_endpoint/$s3_bucket/$object_key" --output "$backup_file"
[[ -s "$backup_file" ]] || die "downloaded backup is empty"
if head -c 5 "$backup_file" | grep -q 'PGDMP'; then
  die "uploaded backup is an unencrypted pg_dump archive"
fi
if grep -a -q 'backup_probe' "$backup_file"; then
  die "uploaded backup contains plaintext probe data"
fi

# Wrong key must not decrypt.
if docker run --rm --user "$(id -u):$(id -g)" \
  --volume "$tmpdir:/work:ro" \
  --entrypoint age \
  "$image" --decrypt --identity /work/keys/wrong.agekey /work/download/latest.dump.age >/dev/null 2>&1; then
  die "wrong age identity unexpectedly decrypted the backup"
fi

# Restore and verify.
docker run --rm --network host \
  --user "$(id -u):$(id -g)" \
  --volume "$tmpdir:/work:ro" \
  --env AGE_IDENTITY_FILE=/work/keys/backup.agekey \
  --env RESTORE_DATABASE_URL="$restore_url" \
  --entrypoint /usr/local/bin/restore.sh \
  "$image" /work/download/latest.dump.age
docker run --rm --network host \
  --env RESTORE_DATABASE_URL="$restore_url" \
  --entrypoint /usr/local/bin/verify-restore.sh \
  "$image"
restored_probe="$(run_psql "$restore_url" --tuples-only --no-align --command "SELECT user_id FROM export_requests WHERE id = '${probe_id}'::uuid;")"
[[ "$restored_probe" == "backup_probe" ]] || die "restored probe row missing (got: $restored_probe)"
DATABASE_URL="$restore_url" \
CLERK_ISSUER="https://issuer.test" \
CLERK_JWKS_URL="https://issuer.test/.well-known/jwks.json" \
  "$server_bin" --migrate-only

log "OK: encrypted backup restored into fresh Postgres 18 and passed Flyway/probe checks"
