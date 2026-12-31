-- P7-F1 Agenda: active due-card partial index for cross-board queries.
CREATE INDEX IF NOT EXISTS idx_cards_user_due_active
    ON cards (user_id, due_at)
    WHERE deleted_at IS NULL AND is_archived = FALSE AND due_at IS NOT NULL;
