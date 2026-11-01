-- Blackbox recordings: the last minute of a player, which the Agent keeps in memory and sends only when the player is
-- flagged or reported. Movement, hits and chat around the moment, as evidence without watching anyone all the time.
-- They go with the flags' retention.
CREATE TABLE blackbox_recordings (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    player_uuid UUID        NOT NULL REFERENCES players (uuid),
    server_id   BIGINT      NOT NULL REFERENCES servers (id),
    recorded_at TIMESTAMPTZ NOT NULL,
    trigger     TEXT        NOT NULL CHECK (trigger IN ('flag', 'report')),
    detail      TEXT,
    -- What the case shows: the hits given and taken, the chat.
    data        JSONB       NOT NULL,
    -- The replay for watching in game: everyone near, the terrain along the way. Packed by the Agent, opaque here.
    replay      BYTEA
);
CREATE INDEX blackbox_player_idx ON blackbox_recordings (player_uuid, recorded_at DESC);
