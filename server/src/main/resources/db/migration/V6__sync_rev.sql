-- Phase 4 delta sync revision columns (P4-03).
ALTER TABLE boards
    ADD COLUMN IF NOT EXISTS sync_rev BIGINT NOT NULL DEFAULT 1;

ALTER TABLE lanes
    ADD COLUMN IF NOT EXISTS updated_rev BIGINT NOT NULL DEFAULT 1;

ALTER TABLE cards
    ADD COLUMN IF NOT EXISTS updated_rev BIGINT NOT NULL DEFAULT 1;

ALTER TABLE checklist_items
    ADD COLUMN IF NOT EXISTS updated_rev BIGINT NOT NULL DEFAULT 1;

ALTER TABLE tags
    ADD COLUMN IF NOT EXISTS updated_rev BIGINT NOT NULL DEFAULT 1;

ALTER TABLE reminders
    ADD COLUMN IF NOT EXISTS updated_rev BIGINT NOT NULL DEFAULT 1;

CREATE OR REPLACE FUNCTION knt_boards_sync_rev() RETURNS TRIGGER AS $$
BEGIN
    IF NEW.sync_rev = OLD.sync_rev THEN
        NEW.sync_rev := OLD.sync_rev + 1;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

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
    UPDATE boards SET sync_rev = sync_rev + 1 WHERE id = b_id RETURNING sync_rev INTO new_rev;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    NEW.updated_rev := COALESCE(new_rev, 1);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_boards_sync_rev ON boards;
CREATE TRIGGER trg_boards_sync_rev
    BEFORE UPDATE ON boards
    FOR EACH ROW EXECUTE FUNCTION knt_boards_sync_rev();

DROP TRIGGER IF EXISTS trg_lanes_sync_rev ON lanes;
CREATE TRIGGER trg_lanes_sync_rev
    BEFORE INSERT OR UPDATE OR DELETE ON lanes
    FOR EACH ROW EXECUTE FUNCTION knt_child_sync_rev();

DROP TRIGGER IF EXISTS trg_cards_sync_rev ON cards;
CREATE TRIGGER trg_cards_sync_rev
    BEFORE INSERT OR UPDATE OR DELETE ON cards
    FOR EACH ROW EXECUTE FUNCTION knt_child_sync_rev();

DROP TRIGGER IF EXISTS trg_checklist_items_sync_rev ON checklist_items;
CREATE TRIGGER trg_checklist_items_sync_rev
    BEFORE INSERT OR UPDATE OR DELETE ON checklist_items
    FOR EACH ROW EXECUTE FUNCTION knt_child_sync_rev();

DROP TRIGGER IF EXISTS trg_tags_sync_rev ON tags;
CREATE TRIGGER trg_tags_sync_rev
    BEFORE INSERT OR UPDATE OR DELETE ON tags
    FOR EACH ROW EXECUTE FUNCTION knt_child_sync_rev();

DROP TRIGGER IF EXISTS trg_reminders_sync_rev ON reminders;
CREATE TRIGGER trg_reminders_sync_rev
    BEFORE INSERT OR UPDATE OR DELETE ON reminders
    FOR EACH ROW EXECUTE FUNCTION knt_child_sync_rev();

CREATE INDEX IF NOT EXISTS idx_boards_user_sync
    ON boards (user_id, id)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_lanes_board_rev
    ON lanes (board_id, updated_rev)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_cards_board_rev
    ON cards (board_id, updated_rev)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_checklist_card_rev
    ON checklist_items (card_id, updated_rev)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_tags_board_rev
    ON tags (board_id, updated_rev)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_reminders_user_rev
    ON reminders (user_id, updated_rev)
    WHERE deleted_at IS NULL;
