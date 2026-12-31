-- Preserve original monthly/yearly repeat day across shorter months and non-leap years.
ALTER TABLE reminders
    ADD COLUMN IF NOT EXISTS repeat_anchor_day INTEGER;

UPDATE reminders
SET repeat_anchor_day = EXTRACT(DAY FROM ((trigger_at AT TIME ZONE 'UTC') + make_interval(mins => COALESCE(tz_offset_minutes, 0))))::integer
WHERE repeat_anchor_day IS NULL AND repeat_rule IN ('monthly', 'yearly');
