-- Track purge revisions for delta resync and index expired soft-deleted rows for the purge runner.
ALTER TABLE boards
    ADD COLUMN IF NOT EXISTS purged_sync_rev BIGINT NOT NULL DEFAULT 0;

CREATE OR REPLACE FUNCTION knt_child_sync_rev() RETURNS TRIGGER AS $$
DECLARE
    b_id UUID;
    new_rev BIGINT;
BEGIN
    IF TG_TABLE_NAME = 'lanes' OR TG_TABLE_NAME = 'cards' OR TG_TABLE_NAME = 'tags' THEN
        IF TG_OP = 'DELETE' THEN
            b_id := OLD.board_id;
        ELSE
            b_id := NEW.board_id;
        END IF;
    ELSIF TG_TABLE_NAME = 'checklist_items' OR TG_TABLE_NAME = 'reminders' THEN
        IF TG_OP = 'DELETE' THEN
            SELECT board_id INTO b_id FROM cards WHERE id = OLD.card_id;
        ELSE
            SELECT board_id INTO b_id FROM cards WHERE id = NEW.card_id;
        END IF;
    END IF;
    IF b_id IS NULL THEN
        IF TG_OP = 'DELETE' THEN
            RETURN OLD;
        ELSE
            RETURN NEW;
        END IF;
    END IF;
    IF TG_OP = 'DELETE' THEN
        UPDATE boards
        SET sync_rev = sync_rev + 1,
            purged_sync_rev = GREATEST(purged_sync_rev, sync_rev + 1)
        WHERE id = b_id;
        RETURN OLD;
    END IF;
    UPDATE boards SET sync_rev = sync_rev + 1 WHERE id = b_id RETURNING sync_rev INTO new_rev;
    NEW.updated_rev := COALESCE(new_rev, 1);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- Force one resync for existing boards so clients cannot retain rows purged before V21.
UPDATE boards
SET sync_rev = sync_rev + 1,
    purged_sync_rev = GREATEST(purged_sync_rev, sync_rev + 1)
WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_boards_deleted_at
    ON boards (deleted_at, id)
    WHERE deleted_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_lanes_deleted_at
    ON lanes (deleted_at, id)
    WHERE deleted_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cards_deleted_at
    ON cards (deleted_at, id)
    WHERE deleted_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_checklist_items_deleted_at
    ON checklist_items (deleted_at, id)
    WHERE deleted_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_tags_deleted_at
    ON tags (deleted_at, id)
    WHERE deleted_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_reminders_deleted_at
    ON reminders (deleted_at, id)
    WHERE deleted_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_focus_sessions_deleted_at
    ON focus_sessions (deleted_at, id)
    WHERE deleted_at IS NOT NULL;
