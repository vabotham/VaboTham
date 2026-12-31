-- Phase 4 recorded Focus Timer sessions (>= 60 seconds) for insights/history.
CREATE TABLE IF NOT EXISTS focus_sessions (
    id UUID PRIMARY KEY,
    user_id TEXT NOT NULL,
    board_id UUID NOT NULL REFERENCES boards(id) ON DELETE CASCADE,
    card_id UUID NOT NULL REFERENCES cards(id) ON DELETE CASCADE,
    started_at TIMESTAMPTZ NOT NULL,
    ended_at TIMESTAMPTZ NOT NULL,
    planned_seconds INTEGER NOT NULL CHECK (planned_seconds BETWEEN 60 AND 14400),
    focused_seconds INTEGER NOT NULL CHECK (focused_seconds BETWEEN 60 AND 86400),
    status TEXT NOT NULL CHECK (status IN ('completed', 'stopped')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_focus_sessions_board_started
    ON focus_sessions (user_id, board_id, started_at DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_focus_sessions_card
    ON focus_sessions (user_id, card_id)
    WHERE deleted_at IS NULL;
