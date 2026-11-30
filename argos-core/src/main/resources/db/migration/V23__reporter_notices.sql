-- Messages for players in game that wait until the player is on a server, such as the note to a reporter that
-- their report led to action.
CREATE TABLE player_notices (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    player_uuid UUID        NOT NULL REFERENCES players (uuid) ON DELETE CASCADE,
    -- The case it is about, so correcting the verdict takes back a note not yet shown.
    case_id     BIGINT REFERENCES cases (id) ON DELETE CASCADE,
    message_key TEXT        NOT NULL,
    args        TEXT[]      NOT NULL DEFAULT '{}',
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX player_notices_player ON player_notices (player_uuid);
CREATE INDEX player_notices_case ON player_notices (case_id);

-- A verdict that waits for a second approval or the ban wave keeps whether its reporters are told once it is
-- carried out. On by default, as in the verdict window.
ALTER TABLE verdict_approvals ADD COLUMN tell_reporters BOOLEAN NOT NULL DEFAULT true;
ALTER TABLE wave_verdicts ADD COLUMN tell_reporters BOOLEAN NOT NULL DEFAULT true;
