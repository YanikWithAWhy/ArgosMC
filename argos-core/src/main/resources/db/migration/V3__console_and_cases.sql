-- Phase 2: Console accounts, the case workflow with risk scores, and the emergency mode.

-- Console accounts are kept apart from staff roles: a role works in game without an account, and an account only
-- works while its owner still has a role. The TOTP secret moves here, encrypted.
ALTER TABLE staff DROP COLUMN totp_secret;

CREATE TABLE console_accounts (
    staff_uuid          UUID PRIMARY KEY REFERENCES staff (uuid) ON DELETE CASCADE,
    password_hash       TEXT        NOT NULL,
    totp_secret         TEXT        NOT NULL,               -- AES-GCM with the key in data/console.key
    totp_last_step      BIGINT      NOT NULL DEFAULT 0,     -- every code works only once
    status              TEXT        NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'ACTIVE', 'LOCKED')),
    status_reason       TEXT,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    approved_by         UUID REFERENCES staff (uuid),
    approved_at         TIMESTAMPTZ,
    password_changed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_login_at       TIMESTAMPTZ
);

-- Only hashes of the session tokens; the token itself lives in the browser's cookie.
CREATE TABLE console_sessions (
    token_hash   TEXT PRIMARY KEY,
    staff_uuid   UUID        NOT NULL REFERENCES staff (uuid) ON DELETE CASCADE,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at   TIMESTAMPTZ NOT NULL,
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    step_up_at   TIMESTAMPTZ,
    user_agent   TEXT
);
CREATE INDEX console_sessions_staff_idx ON console_sessions (staff_uuid);

-- One-time links from /console setup.
CREATE TABLE console_setup_tokens (
    token_hash  TEXT PRIMARY KEY,
    staff_uuid  UUID        NOT NULL REFERENCES staff (uuid) ON DELETE CASCADE,
    totp_secret TEXT,                                       -- chosen when the link is opened, encrypted
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at  TIMESTAMPTZ NOT NULL,
    used_at     TIMESTAMPTZ
);

-- Settings changed at runtime, e.g. the emergency mode.
CREATE TABLE core_settings (
    key        TEXT PRIMARY KEY,
    value      JSONB       NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by UUID REFERENCES staff (uuid)
);

-- What the login servers' configs say about /punish in game, as of their last connection.
ALTER TABLE servers ADD COLUMN ingame_punishments BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE cases ADD COLUMN origin TEXT NOT NULL DEFAULT 'REPORT'
    CHECK (origin IN ('REPORT', 'FLAGS', 'SECURITY_BAN', 'STAFF'));
ALTER TABLE cases ADD COLUMN scored_at TIMESTAMPTZ;
-- Risk plus urgency: the order of the case queue.
ALTER TABLE cases ADD COLUMN score SMALLINT GENERATED ALWAYS AS (risk + urgency) STORED;
CREATE INDEX cases_queue_idx ON cases (score DESC) WHERE status <> 'CLOSED';
CREATE INDEX cases_target_idx ON cases (target_uuid, opened_at);

-- What happened to a case: assignments, status changes, verdicts, corrections.
CREATE TABLE case_events (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    case_id     BIGINT      NOT NULL REFERENCES cases (id) ON DELETE CASCADE,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    actor_uuid  UUID REFERENCES staff (uuid),
    kind        TEXT        NOT NULL,
    details     JSONB
);
CREATE INDEX case_events_case_idx ON case_events (case_id, occurred_at);

ALTER TABLE notes ADD COLUMN case_id BIGINT REFERENCES cases (id) ON DELETE SET NULL;
CREATE INDEX notes_player_idx ON notes (player_uuid, created_at);

-- A security ban the verdict of a case replaced or lifted. Correcting the verdict restores it.
ALTER TABLE punishments ADD COLUMN lifted_by_case BIGINT REFERENCES cases (id);
CREATE INDEX punishments_case_idx ON punishments (case_id);

-- Guidance for staff in the Console, e.g. what counts as advertising.
ALTER TABLE punishment_reasons ADD COLUMN description TEXT;

CREATE INDEX reports_case_idx ON reports (case_id);
CREATE INDEX reports_reporter_idx ON reports (reporter_uuid);
