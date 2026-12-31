-- Normalize legacy 'weekdays' reminders removed in #150 to the supported 'weekly' rule.
UPDATE reminders
SET repeat_rule = 'weekly'
WHERE repeat_rule = 'weekdays';

-- Enforce the canonical ReminderRepeat enum values at the database boundary.
ALTER TABLE reminders
ADD CONSTRAINT reminders_repeat_rule_check
CHECK (repeat_rule IN ('none', 'daily', 'weekly', 'monthly', 'yearly'));
