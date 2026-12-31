-- Performance & pagination indexes matching actual route query ORDER BY / WHERE clauses.
CREATE INDEX IF NOT EXISTS idx_boards_user_id_active
    ON boards (user_id, id)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_cards_board_active
    ON cards (board_id, lane_id, position)
    WHERE deleted_at IS NULL AND is_archived = FALSE;

CREATE INDEX IF NOT EXISTS idx_cards_lane_all_active
    ON cards (lane_id)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_cards_board_archived_id
    ON cards (board_id, id)
    WHERE deleted_at IS NULL AND is_archived = TRUE;

CREATE INDEX IF NOT EXISTS idx_card_tags_tag_user
    ON card_tags (tag_id, user_id);

CREATE INDEX IF NOT EXISTS idx_reminders_user_effective
    ON reminders (user_id, (COALESCE(snoozed_until, trigger_at)))
    WHERE deleted_at IS NULL AND dismissed_at IS NULL;
