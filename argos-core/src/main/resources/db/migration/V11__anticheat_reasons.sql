-- Reasons a justified verdict needs to confirm anticheat flags: a player punished for insults who was also flagged by
-- Reach says nothing about Reach.
ALTER TABLE punishment_reasons ADD COLUMN anticheat BOOLEAN NOT NULL DEFAULT false;
UPDATE punishment_reasons SET anticheat = true WHERE code IN ('hacking', 'unfair_mods');
