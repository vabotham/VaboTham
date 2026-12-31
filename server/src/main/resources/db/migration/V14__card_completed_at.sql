-- Track when active cards enter a Done lane for Focus vs. Finished Cards insights.
ALTER TABLE cards ADD COLUMN IF NOT EXISTS completed_at TIMESTAMPTZ NULL;

CREATE INDEX IF NOT EXISTS idx_cards_user_completed_at
    ON cards (user_id, completed_at DESC)
    WHERE deleted_at IS NULL AND completed_at IS NOT NULL;

UPDATE cards c
SET completed_at = c.updated_at
FROM lanes l
WHERE l.id = c.lane_id
  AND l.user_id = c.user_id
  AND l.deleted_at IS NULL
  AND COALESCE(l.is_done, FALSE) = TRUE
  AND c.deleted_at IS NULL
  AND COALESCE(c.is_template, FALSE) = FALSE
  AND c.completed_at IS NULL;
