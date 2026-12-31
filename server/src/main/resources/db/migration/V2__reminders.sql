-- Phase 2: Card reminders & scheduled notifications (Neon PostgreSQL)
CREATE TABLE IF NOT EXISTS reminders (
    id UUID PRIMARY KEY,
    user_id TEXT NOT NULL,
    card_id UUID NOT NULL REFERENCES cards(id) ON DELETE CASCADE,
    kind TEXT NOT NULL DEFAULT 'custom',
    trigger_at TIMESTAMPTZ NOT NULL,
    snoozed_until TIMESTAMPTZ,
    fired_at TIMESTAMPTZ,
    dismissed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_reminders_user_active
    ON reminders (user_id, trigger_at)
    WHERE deleted_at IS NULL AND dismissed_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_reminders_card_active
    ON reminders (card_id, trigger_at)
    WHERE deleted_at IS NULL;
