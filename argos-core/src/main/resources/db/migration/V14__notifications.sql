-- Discord webhooks that Managers set up in the Console; each gets the events chosen for it. The address is a secret,
-- since anyone with it can post to the channel, so it is stored encrypted with the Console key. url_hint tells
-- webhooks apart without showing the secret part.
CREATE TABLE notification_webhooks (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name         TEXT        NOT NULL,
    url          TEXT        NOT NULL,
    url_hint     TEXT        NOT NULL,
    events       TEXT[]      NOT NULL DEFAULT '{}',
    enabled      BOOLEAN     NOT NULL DEFAULT TRUE,
    created_by   UUID REFERENCES players (uuid),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_sent_at TIMESTAMPTZ,
    last_error   TEXT
);

-- A case is announced as critical once; dropping below and rising again stays quiet. Cases that are critical already
-- count as announced, so the first webhook does not get a flood of old cases.
ALTER TABLE cases ADD COLUMN critical_notified_at TIMESTAMPTZ;
UPDATE cases SET critical_notified_at = now() WHERE status <> 'CLOSED' AND score >= 80;
