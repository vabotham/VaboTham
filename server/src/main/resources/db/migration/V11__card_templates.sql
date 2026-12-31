-- P7-F2 Card Templates: mark reusable template cards and index template lookups.
ALTER TABLE cards
    ADD COLUMN IF NOT EXISTS is_template BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_cards_board_template
    ON cards (board_id, position)
    WHERE deleted_at IS NULL AND is_template = TRUE;

DROP INDEX IF EXISTS idx_cards_user_due_active;

CREATE INDEX idx_cards_user_due_active
    ON cards (user_id, due_at)
    WHERE deleted_at IS NULL AND is_archived = FALSE AND is_template = FALSE AND due_at IS NOT NULL;
