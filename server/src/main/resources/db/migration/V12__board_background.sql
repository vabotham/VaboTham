-- P7-F3 Board Background Presets: curated built-in subtle canvas backgrounds.
ALTER TABLE boards
    ADD COLUMN IF NOT EXISTS background_preset TEXT NOT NULL DEFAULT 'default';
