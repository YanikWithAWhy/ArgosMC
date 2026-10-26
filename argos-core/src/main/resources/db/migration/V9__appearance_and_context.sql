-- How each staff member likes the Console to look; it follows them to every browser.
ALTER TABLE console_accounts ADD COLUMN theme TEXT NOT NULL DEFAULT 'system'
    CHECK (theme IN ('system', 'light', 'dark'));
ALTER TABLE console_accounts ADD COLUMN accent TEXT NOT NULL DEFAULT 'peacock';

-- "What happened around this moment" reads one server's events over a few minutes.
CREATE INDEX events_server_idx ON events (server_id, occurred_at);

-- Kills show in the killer's timeline too.
CREATE INDEX events_killer_idx ON events ((data->>'killer'), occurred_at) WHERE type = 'death';
