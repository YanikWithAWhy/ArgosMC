-- Accounts that played from the same internet connection. The table of V1 was never written to; it is replaced by
-- one row per pair and connection, so each connection keeps its own strength and the links go with the hashed
-- address once the retention job deletes it.
DROP TABLE alt_links;
CREATE TABLE alt_links (
    account_a  UUID        NOT NULL REFERENCES players (uuid) ON DELETE CASCADE,
    account_b  UUID        NOT NULL REFERENCES players (uuid) ON DELETE CASCADE,
    ip_hash_id BIGINT      NOT NULL REFERENCES ip_hashes (id) ON DELETE CASCADE,
    -- How sure the link is, from how many accounts used the connection and whether it is a VPN.
    confidence REAL        NOT NULL CHECK (confidence BETWEEN 0 AND 1),
    -- From when both had played from it, to the last time one of them did.
    first_seen TIMESTAMPTZ NOT NULL,
    last_seen  TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (account_a, account_b, ip_hash_id),
    CHECK (account_a < account_b)
);
CREATE INDEX alt_links_b ON alt_links (account_b);
CREATE INDEX alt_links_address ON alt_links (ip_hash_id);

-- Seeing linked accounts goes with seeing connections.
UPDATE staff_roles SET permissions = array_append(permissions, 'players.links')
WHERE 'players.connections' = ANY (permissions) AND NOT 'players.links' = ANY (permissions);

-- A rule for the join, in test mode like every rule Argos brings along: it only records what it would do.
INSERT INTO panoptes_rules (name, triggers, blocks, sort_order) VALUES
    ('Linked to a banned account', '{join}', '[{"if": {"type": "banned_alt"}, "then": [
        {"do": {"type": "open_case"}}, {"do": {"type": "notify"}}]}]', 60);
