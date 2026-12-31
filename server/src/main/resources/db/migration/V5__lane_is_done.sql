-- Mark a lane as a "Done lane" so cards placed in it render as completed.
ALTER TABLE lanes
    ADD COLUMN IF NOT EXISTS is_done BOOLEAN NOT NULL DEFAULT FALSE;
