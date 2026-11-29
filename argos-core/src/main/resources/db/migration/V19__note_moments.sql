-- A note can point at a moment of the player's activity: a mark, which the activity window shows at that moment
-- instead of when it was written.
ALTER TABLE notes ADD COLUMN moment timestamptz;
