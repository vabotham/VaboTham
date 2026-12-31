-- Issue #140: Board description column and pattern-only background presets.
ALTER TABLE boards
    ADD COLUMN IF NOT EXISTS description TEXT NOT NULL DEFAULT '';

UPDATE boards
SET background_preset = 'default'
WHERE background_preset NOT IN ('default', 'dot_grid', 'grid', 'crosshatch', 'diagonal', 'waves', 'soft_glow');
