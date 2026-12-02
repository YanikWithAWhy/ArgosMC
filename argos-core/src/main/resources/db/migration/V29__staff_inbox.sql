-- The bell in the Console: what happened to a staff member's own cases, to cases they follow, and what waits for them.
CREATE TABLE staff_notifications (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    staff_uuid UUID        NOT NULL REFERENCES players (uuid) ON DELETE CASCADE,
    -- What kind of news, for the icon: assigned, report, note, verdict, approval, appeal, access, ...
    kind       TEXT        NOT NULL,
    case_id    BIGINT REFERENCES cases (id) ON DELETE CASCADE,
    actor_uuid UUID REFERENCES players (uuid) ON DELETE SET NULL,
    -- The sentence as shown, with names as they were then.
    text       TEXT        NOT NULL,
    -- Where a click on it leads in the Console.
    link       TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    read_at    TIMESTAMPTZ
);
CREATE INDEX staff_notifications_inbox ON staff_notifications (staff_uuid, id);
CREATE INDEX staff_notifications_unread ON staff_notifications (staff_uuid) WHERE read_at IS NULL;

-- Cases a staff member follows, to hear about them without having them.
CREATE TABLE case_followers (
    case_id    BIGINT      NOT NULL REFERENCES cases (id) ON DELETE CASCADE,
    staff_uuid UUID        NOT NULL REFERENCES players (uuid) ON DELETE CASCADE,
    since      TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (case_id, staff_uuid)
);
CREATE INDEX case_followers_staff ON case_followers (staff_uuid);
