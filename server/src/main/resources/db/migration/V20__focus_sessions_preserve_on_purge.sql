-- Preserve active-board Focus history when soft-deleted cards are permanently purged (#191).
ALTER TABLE focus_sessions
    ALTER COLUMN card_id DROP NOT NULL;

ALTER TABLE focus_sessions
    ADD COLUMN IF NOT EXISTS card_title_snapshot TEXT;

DO $$
DECLARE
    con_name TEXT;
BEGIN
    SELECT con.conname
    INTO con_name
    FROM pg_constraint con
    JOIN pg_class rel ON rel.oid = con.conrelid
    JOIN pg_attribute att ON att.attrelid = rel.oid AND att.attnum = con.conkey[1]
    WHERE rel.relname = 'focus_sessions'
      AND con.contype = 'f'
      AND array_length(con.conkey, 1) = 1
      AND att.attname = 'card_id';

    IF con_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE focus_sessions DROP CONSTRAINT %I', con_name);
    END IF;
END $$;

ALTER TABLE focus_sessions
    ADD CONSTRAINT focus_sessions_card_id_fkey
    FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE SET NULL;

UPDATE focus_sessions fs
SET card_title_snapshot = c.title
FROM cards c
WHERE c.id = fs.card_id
  AND c.user_id = fs.user_id
  AND fs.deleted_at IS NULL
  AND fs.card_title_snapshot IS NULL;

CREATE OR REPLACE FUNCTION knt_snapshot_focus_card_title() RETURNS TRIGGER AS $$
BEGIN
    UPDATE focus_sessions
    SET card_title_snapshot = OLD.title
    WHERE user_id = OLD.user_id
      AND card_id = OLD.id
      AND deleted_at IS NULL
      AND card_title_snapshot IS DISTINCT FROM OLD.title;
    RETURN OLD;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_cards_snapshot_focus_title ON cards;
CREATE TRIGGER trg_cards_snapshot_focus_title
    BEFORE DELETE ON cards
    FOR EACH ROW EXECUTE FUNCTION knt_snapshot_focus_card_title();
