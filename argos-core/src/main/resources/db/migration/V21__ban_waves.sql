-- Ban waves: justified verdicts for reasons marked in the catalogue wait and are carried out together, at a random
-- time on chosen days, so cheaters cannot tell which cheat gave them away. Off until a Manager switches them on.

-- Reasons whose verdicts wait for the next wave; none to start with, so an update changes nothing.
ALTER TABLE punishment_reasons ADD COLUMN ban_wave BOOLEAN NOT NULL DEFAULT false;

-- A verdict waiting for a second approval remembers whether its decider chose to punish at once.
ALTER TABLE verdict_approvals ADD COLUMN at_once BOOLEAN NOT NULL DEFAULT false;

-- Verdicts waiting for the next wave. The case stays open until the wave carries the verdict out.
CREATE TABLE wave_verdicts (
    case_id       BIGINT PRIMARY KEY REFERENCES cases (id) ON DELETE CASCADE,
    decided_by    UUID        NOT NULL REFERENCES players (uuid),
    decided_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    reasons       TEXT[]      NOT NULL,
    ip_ban        BOOLEAN     NOT NULL,
    justification TEXT        NOT NULL,
    -- Why the last wave could not carry it out, e.g. its decider has no staff role any more.
    failure       TEXT
);
