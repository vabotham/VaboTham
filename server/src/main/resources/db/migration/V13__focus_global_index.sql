-- Cross-board Focus stats and session history indexes.
CREATE INDEX IF NOT EXISTS idx_focus_sessions_user_started
    ON focus_sessions (user_id, started_at DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_focus_sessions_user_id_desc
    ON focus_sessions (user_id, id DESC)
    WHERE deleted_at IS NULL;
