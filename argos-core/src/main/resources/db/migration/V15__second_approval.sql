-- A role can be set so that its permanent bans need a second person: such a verdict waits until someone else who
-- may ban permanently, of at least the same rank, approves it. The owner role never waits.
ALTER TABLE staff_roles ADD COLUMN second_approval BOOLEAN NOT NULL DEFAULT FALSE;

-- A verdict waiting for its second approval. It is carried out as its decider gave it; the approver is recorded.
CREATE TABLE verdict_approvals (
    case_id       BIGINT PRIMARY KEY REFERENCES cases (id) ON DELETE CASCADE,
    requested_by  UUID        NOT NULL REFERENCES players (uuid),
    requested_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- The decider's rank when they asked: approvers need at least this rank.
    min_rank      INTEGER     NOT NULL,
    reasons       TEXT[]      NOT NULL,
    ip_ban        BOOLEAN     NOT NULL,
    justification TEXT        NOT NULL
);
