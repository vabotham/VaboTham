-- Phase 4 lane header prefix mode: color dot | built-in icon/emoji | none.
ALTER TABLE lanes
    ADD COLUMN IF NOT EXISTS prefix_mode TEXT NOT NULL DEFAULT 'color'
        CHECK (prefix_mode IN ('none', 'color', 'icon'));

ALTER TABLE lanes
    ADD COLUMN IF NOT EXISTS icon_kind TEXT
        CHECK (icon_kind IS NULL OR icon_kind IN ('builtin', 'emoji'));

ALTER TABLE lanes
    ADD COLUMN IF NOT EXISTS icon_value TEXT;

