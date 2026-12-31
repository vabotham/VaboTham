CREATE TABLE IF NOT EXISTS pending_account_deletions (
    user_id TEXT PRIMARY KEY,
    requested_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    intent_version BIGINT NOT NULL DEFAULT 1,
    active_count INTEGER NOT NULL DEFAULT 0,
    clerk_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    clerk_deleted_at TIMESTAMPTZ,
    db_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    db_deleted_at TIMESTAMPTZ,
    media_deleted BOOLEAN NOT NULL DEFAULT TRUE,
    last_error TEXT,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_pending_account_deletions_work
    ON pending_account_deletions (clerk_deleted, db_deleted, requested_at)
    WHERE NOT (clerk_deleted AND db_deleted AND media_deleted);

CREATE INDEX IF NOT EXISTS idx_pending_account_deletions_tombstone_prune
    ON pending_account_deletions (db_deleted_at)
    WHERE clerk_deleted AND db_deleted AND media_deleted;
