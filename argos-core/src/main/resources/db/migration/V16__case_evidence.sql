-- Screenshots and clips at a case. Images are never kept as uploaded: the Core decodes them and writes a fresh PNG
-- or JPEG from the pixels alone, so no metadata (such as where a photo was taken) and nothing hidden in the file
-- survives. Clips stay on YouTube, Streamable, Twitch or Medal; only a link the Core built itself is stored.
CREATE TABLE case_evidence (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    case_id    BIGINT      NOT NULL REFERENCES cases (id) ON DELETE CASCADE,
    kind       TEXT        NOT NULL CHECK (kind IN ('IMAGE', 'LINK')),
    caption    TEXT,
    added_by   UUID        NOT NULL REFERENCES players (uuid),
    added_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Images
    content    BYTEA,
    mime       TEXT CHECK (mime IN ('image/png', 'image/jpeg')),
    width      INTEGER,
    height     INTEGER,
    -- Links
    url        TEXT,
    provider   TEXT CHECK (provider IN ('youtube', 'streamable', 'twitch', 'medal')),
    video_id   TEXT
);
CREATE INDEX case_evidence_case_idx ON case_evidence (case_id);
