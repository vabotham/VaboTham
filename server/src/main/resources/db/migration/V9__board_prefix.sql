-- Board header prefix: accent color dot or emoji (no built-in icons).
ALTER TABLE boards
    ADD COLUMN IF NOT EXISTS prefix_mode TEXT NOT NULL DEFAULT 'color'
        CHECK (prefix_mode IN ('color', 'icon'));

ALTER TABLE boards
    ADD COLUMN IF NOT EXISTS icon_kind TEXT
        CHECK (icon_kind IS NULL OR icon_kind = 'emoji');

ALTER TABLE boards
    ADD COLUMN IF NOT EXISTS icon_value TEXT;
