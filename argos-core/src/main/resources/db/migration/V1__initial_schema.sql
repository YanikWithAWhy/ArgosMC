-- First draft of the Argos schema, following the data model in the project plan.
-- Until the first public release this file may still change; afterwards only new migrations are added.

CREATE TABLE servers (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name             TEXT        NOT NULL UNIQUE,
    role             TEXT        NOT NULL CHECK (role IN ('AGENT', 'GATEWAY')),
    server_group     TEXT,
    token_hash       TEXT        NOT NULL UNIQUE,
    platform         TEXT,
    platform_version TEXT,
    plugin_version   TEXT,
    protocol_version INTEGER,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen        TIMESTAMPTZ,
    revoked_at       TIMESTAMPTZ
);

CREATE TABLE players (
    uuid             UUID PRIMARY KEY,
    name             TEXT        NOT NULL,
    platform         TEXT        NOT NULL DEFAULT 'java' CHECK (platform IN ('java', 'bedrock')),
    xuid             TEXT,
    first_seen       TIMESTAMPTZ NOT NULL,
    last_seen        TIMESTAMPTZ NOT NULL,
    playtime_seconds BIGINT      NOT NULL DEFAULT 0
);
CREATE INDEX players_name_idx ON players (lower(name));

CREATE TABLE name_history (
    player_uuid UUID        NOT NULL REFERENCES players (uuid) ON DELETE CASCADE,
    name        TEXT        NOT NULL,
    seen_from   TIMESTAMPTZ NOT NULL,
    seen_to     TIMESTAMPTZ,
    PRIMARY KEY (player_uuid, name, seen_from)
);

-- IP addresses are never stored. The Core keeps keyed hashes (HMAC) of the address and of its subnet
-- (/24 or /64), plus what it derived from the address before discarding it.
CREATE TABLE ip_hashes (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ip_hmac     TEXT        NOT NULL UNIQUE,
    subnet_hmac TEXT        NOT NULL,
    asn         INTEGER,
    provider    TEXT,
    country     CHAR(2),
    vpn         BOOLEAN,
    first_seen  TIMESTAMPTZ NOT NULL,
    last_seen   TIMESTAMPTZ NOT NULL
);
CREATE INDEX ip_hashes_subnet_idx ON ip_hashes (subnet_hmac);

-- Raw observations from Agents and Gateways. Partitioned by time, so expired data is dropped per partition.
-- Only the default partition exists for now; monthly partitions come with the retention job.
CREATE TABLE events (
    id          UUID        NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    server_id   BIGINT      NOT NULL REFERENCES servers (id),
    type        TEXT        NOT NULL,
    player_uuid UUID,
    player_name TEXT,
    data        JSONB,
    PRIMARY KEY (id, occurred_at)
) PARTITION BY RANGE (occurred_at);
CREATE TABLE events_default PARTITION OF events DEFAULT;
CREATE INDEX events_player_idx ON events (player_uuid, occurred_at);
CREATE INDEX events_type_idx ON events (type, occurred_at);

CREATE TABLE sessions (
    id             UUID        NOT NULL,
    player_uuid    UUID        NOT NULL,
    started_at     TIMESTAMPTZ NOT NULL,
    ended_at       TIMESTAMPTZ,
    gateway_id     BIGINT REFERENCES servers (id),
    ip_hash_id     BIGINT REFERENCES ip_hashes (id),
    client_brand   TEXT,
    client_version TEXT,
    client_info    JSONB,
    PRIMARY KEY (id, started_at)
) PARTITION BY RANGE (started_at);
CREATE TABLE sessions_default PARTITION OF sessions DEFAULT;
CREATE INDEX sessions_player_idx ON sessions (player_uuid, started_at);
CREATE INDEX sessions_ip_idx ON sessions (ip_hash_id);

CREATE TABLE flags (
    id          UUID        NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    player_uuid UUID        NOT NULL,
    server_id   BIGINT      NOT NULL REFERENCES servers (id),
    source      TEXT        NOT NULL,             -- 'argos', 'grim', 'vulcan', ...
    check_name  TEXT        NOT NULL,
    severity    SMALLINT    NOT NULL,
    confidence  REAL        NOT NULL CHECK (confidence BETWEEN 0 AND 1),
    flag_count  INTEGER     NOT NULL DEFAULT 1,   -- flags folded into this cluster
    context     JSONB,
    PRIMARY KEY (id, occurred_at)
) PARTITION BY RANGE (occurred_at);
CREATE TABLE flags_default PARTITION OF flags DEFAULT;
CREATE INDEX flags_player_idx ON flags (player_uuid, occurred_at);

-- Console accounts. A new account stays PENDING until a Senior-Admin approves it.
CREATE TABLE staff (
    uuid        UUID PRIMARY KEY REFERENCES players (uuid),
    role        TEXT CHECK (role IN ('SUPPORTER', 'MODERATOR', 'SENIOR_MODERATOR', 'ADMIN', 'SENIOR_ADMIN')),
    permissions TEXT[]      NOT NULL DEFAULT '{}',
    status      TEXT        NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'ACTIVE', 'LOCKED')),
    approved_by UUID REFERENCES staff (uuid),
    approved_at TIMESTAMPTZ,
    totp_secret TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE staff_passkeys (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    staff_uuid    UUID        NOT NULL REFERENCES staff (uuid) ON DELETE CASCADE,
    credential_id BYTEA       NOT NULL UNIQUE,
    public_key    BYTEA       NOT NULL,
    sign_count    BIGINT      NOT NULL DEFAULT 0,
    label         TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_used_at  TIMESTAMPTZ
);

CREATE TABLE staff_backup_codes (
    staff_uuid UUID NOT NULL REFERENCES staff (uuid) ON DELETE CASCADE,
    code_hash  TEXT NOT NULL,
    used_at    TIMESTAMPTZ,
    PRIMARY KEY (staff_uuid, code_hash)
);

CREATE TABLE cases (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    target_uuid     UUID        NOT NULL REFERENCES players (uuid),
    status          TEXT        NOT NULL DEFAULT 'NEW' CHECK (status IN ('NEW', 'IN_PROGRESS', 'WAITING', 'CLOSED')),
    risk            SMALLINT    NOT NULL DEFAULT 0,
    urgency         SMALLINT    NOT NULL DEFAULT 0,
    score_breakdown JSONB,
    assignee_uuid   UUID REFERENCES staff (uuid),
    resolution      TEXT CHECK (resolution IN ('JUSTIFIED', 'UNJUSTIFIED', 'UNCLEAR')),
    justification   TEXT,
    opened_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    decided_at      TIMESTAMPTZ,
    decided_by      UUID REFERENCES staff (uuid)
);
-- At most one open case per player.
CREATE UNIQUE INDEX cases_one_open_per_player ON cases (target_uuid) WHERE status <> 'CLOSED';

CREATE TABLE reports (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    reporter_uuid UUID        NOT NULL REFERENCES players (uuid),
    target_uuid   UUID        NOT NULL REFERENCES players (uuid),
    server_id     BIGINT REFERENCES servers (id),
    category      TEXT        NOT NULL,
    comment       TEXT,
    evidence      JSONB,
    case_id       BIGINT REFERENCES cases (id),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX reports_target_idx ON reports (target_uuid, created_at);

-- The punishment catalogue: each reason escalates through its levels with every repeat offence.
-- Senior-Admins will maintain it in the Console; V2 fills in a starting catalogue.
CREATE TABLE punishment_reasons (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code       TEXT    NOT NULL UNIQUE,      -- typed in commands, e.g. 'hacking'
    name       TEXT    NOT NULL,             -- shown to players and staff
    kind       TEXT    NOT NULL CHECK (kind IN ('BAN', 'MUTE', 'WARN')),
    levels     JSONB   NOT NULL,             -- duration per offence, e.g. ["P30D", "P90D", "permanent"]
    sort_order INTEGER NOT NULL DEFAULT 0,
    active     BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE punishments (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    target_uuid   UUID        NOT NULL REFERENCES players (uuid),
    type          TEXT        NOT NULL CHECK (type IN ('WARN', 'KICK', 'MUTE', 'BAN', 'IP_BAN', 'SECURITY_BAN')),
    reason_ids    BIGINT[]    NOT NULL DEFAULT '{}',
    levels        INTEGER[]   NOT NULL DEFAULT '{}',
    justification TEXT        NOT NULL,
    ip_hash_id    BIGINT REFERENCES ip_hashes (id),
    issued_by     UUID REFERENCES staff (uuid),
    issuer_role   TEXT,
    source        TEXT        NOT NULL CHECK (source IN ('CONSOLE', 'INGAME', 'EMERGENCY')),
    case_id       BIGINT REFERENCES cases (id),
    starts_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    ends_at       TIMESTAMPTZ,                 -- NULL: permanent, or until the case is decided (security ban)
    revoked_at    TIMESTAMPTZ,
    revoked_by    UUID REFERENCES staff (uuid),
    revoke_reason TEXT
);
CREATE INDEX punishments_target_idx ON punishments (target_uuid, starts_at);
CREATE INDEX punishments_active_idx ON punishments (type, ends_at) WHERE revoked_at IS NULL;

CREATE TABLE alt_links (
    account_a  UUID        NOT NULL REFERENCES players (uuid),
    account_b  UUID        NOT NULL REFERENCES players (uuid),
    signal     TEXT        NOT NULL,
    confidence REAL        NOT NULL CHECK (confidence BETWEEN 0 AND 1),
    first_seen TIMESTAMPTZ NOT NULL,
    last_seen  TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (account_a, account_b, signal),
    CHECK (account_a < account_b)
);

CREATE TABLE statements (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    case_id     BIGINT      NOT NULL REFERENCES cases (id),
    player_uuid UUID        NOT NULL REFERENCES players (uuid),
    body        TEXT        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE notes (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    player_uuid UUID        NOT NULL REFERENCES players (uuid),
    author_uuid UUID        NOT NULL REFERENCES staff (uuid),
    body        TEXT        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    edited_at   TIMESTAMPTZ
);

-- Append-only: rows are never updated, only removed by the retention job.
CREATE TABLE audit_log (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    actor_uuid  UUID,
    action      TEXT        NOT NULL,
    target_uuid UUID,
    details     JSONB
);
CREATE INDEX audit_log_actor_idx ON audit_log (actor_uuid, occurred_at);
CREATE INDEX audit_log_target_idx ON audit_log (target_uuid, occurred_at);

CREATE TABLE check_profiles (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    server_group TEXT  NOT NULL UNIQUE,
    settings     JSONB NOT NULL DEFAULT '{}'
);
