-- What each staff member does not want the bell to tell them; everything else it tells.
CREATE TABLE inbox_settings (
    staff_uuid UUID        PRIMARY KEY REFERENCES players (uuid) ON DELETE CASCADE,
    muted      TEXT[]      NOT NULL DEFAULT '{}',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
