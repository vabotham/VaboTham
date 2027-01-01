-- Backfill completed_at for cards created/imported into Done lanes without it.
UPDATE cards c
SET completed_at = c.updated_at
FROM lanes l
JOIN boards b ON b.id = l.board_id AND b.user_id = l.user_id
WHERE l.id = c.lane_id
  AND l.user_id = c.user_id
  AND COALESCE(l.is_done, FALSE) = TRUE
  AND COALESCE(c.is_template, FALSE) = FALSE
  AND c.completed_at IS NULL;
