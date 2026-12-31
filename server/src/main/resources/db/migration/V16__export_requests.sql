-- Self-service JSON export requests: rolling one-hour cooldown without external queue/bucket infrastructure.
CREATE TABLE IF NOT EXISTS export_requests (
    id UUID PRIMARY KEY,
    user_id TEXT NOT NULL,
    requested_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_export_requests_user_requested
    ON export_requests (user_id, requested_at DESC);

CREATE INDEX IF NOT EXISTS idx_export_requests_requested
    ON export_requests (requested_at);
