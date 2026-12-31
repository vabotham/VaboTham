-- Google Keep-style repeating reminders (Neon PostgreSQL)
ALTER TABLE reminders
    ADD COLUMN IF NOT EXISTS repeat_rule TEXT NOT NULL DEFAULT 'none',
    ADD COLUMN IF NOT EXISTS tz_offset_minutes INTEGER NOT NULL DEFAULT 0;
