-- Appeals: a banned or muted player asks for their punishment to be lifted, on the Core's appeal page with their
-- name and the punishment's ID, or with /appeal in game. One appeal per punishment; staff accept it, which revokes
-- the punishment, or turn it down.
CREATE TABLE appeals (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    punishment_id BIGINT      NOT NULL UNIQUE REFERENCES punishments (id),
    player_uuid   UUID        NOT NULL REFERENCES players (uuid),
    source        TEXT        NOT NULL CHECK (source IN ('WEB', 'INGAME')),
    text          TEXT        NOT NULL,
    status        TEXT        NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'ACCEPTED', 'REJECTED')),
    -- What the player reads, and what only staff read.
    reply         TEXT,
    note          TEXT,
    decided_by    UUID REFERENCES staff (uuid),
    decided_at    TIMESTAMPTZ,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX appeals_open_idx ON appeals (created_at) WHERE status = 'OPEN';
CREATE INDEX appeals_player_idx ON appeals (player_uuid);

-- Who may revoke punishments decides appeals; Admins see the status page. Managers may anyway.
UPDATE staff_roles SET permissions = array_append(permissions, 'appeals.decide')
WHERE 'punish.revoke' = ANY (permissions);
UPDATE staff_roles SET permissions = array_append(permissions, 'status.view') WHERE name = 'Admin';
