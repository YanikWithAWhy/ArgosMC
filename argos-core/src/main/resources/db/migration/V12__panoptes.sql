-- Panoptes: rules Argos runs on the game servers when something happens, such as a chat message, a join or a flag,
-- and what they did.

-- Word lists: one per language from the LDNOOBW collection (CC-BY-4.0), lists from a link or an upload, and the
-- network's own words. The Core fetches lists with a link and keeps a copy here.
CREATE TABLE panoptes_word_lists (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    kind       TEXT        NOT NULL CHECK (kind IN ('BUILTIN', 'URL', 'UPLOAD', 'OWN')),
    name       TEXT        NOT NULL,
    language   TEXT,
    url        TEXT,
    enabled    BOOLEAN     NOT NULL DEFAULT true,
    words      TEXT[]      NOT NULL DEFAULT '{}',
    fetched_at TIMESTAMPTZ,
    error      TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO panoptes_word_lists (kind, name, language, url, enabled)
SELECT 'BUILTIN', l.name, l.code,
       'https://raw.githubusercontent.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words/master/' || l.code,
       l.code IN ('de', 'en', 'es', 'fr', 'it', 'nl', 'pl', 'pt', 'ru', 'tr', 'cs')
FROM (VALUES ('ar', 'Arabic'), ('cs', 'Czech'), ('da', 'Danish'), ('de', 'German'), ('en', 'English'),
             ('eo', 'Esperanto'), ('es', 'Spanish'), ('fa', 'Persian'), ('fi', 'Finnish'), ('fil', 'Filipino'),
             ('fr', 'French'), ('hi', 'Hindi'), ('hu', 'Hungarian'), ('it', 'Italian'), ('ja', 'Japanese'),
             ('ko', 'Korean'), ('nl', 'Dutch'), ('no', 'Norwegian'), ('pl', 'Polish'), ('pt', 'Portuguese'),
             ('ru', 'Russian'), ('sv', 'Swedish'), ('th', 'Thai'), ('tr', 'Turkish'), ('zh', 'Chinese'))
     AS l (code, name);
INSERT INTO panoptes_word_lists (kind, name, enabled) VALUES ('OWN', 'Own words', true);

-- A rule waits for its triggers and walks its blocks: {"if": condition, "then": [...], "else": [...]} or
-- {"do": action}; see dev.argos.protocol.rpc.PanoptesRules.
CREATE TABLE panoptes_rules (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name       TEXT        NOT NULL,
    triggers   TEXT[]      NOT NULL,
    blocks     JSONB       NOT NULL DEFAULT '[]',
    enabled    BOOLEAN     NOT NULL DEFAULT true,
    test_mode  BOOLEAN     NOT NULL DEFAULT true,
    sort_order INTEGER     NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO panoptes_rules (name, triggers, blocks, sort_order) VALUES
    ('Words from the word lists', '{chat,private,sign,book}', '[{"if": {"type": "words"}, "then": [
        {"do": {"type": "block"}},
        {"if": {"type": "count", "count": 3, "minutes": 10}, "then": [
            {"do": {"type": "notify"}}, {"do": {"type": "reset_count"}}]}]}]', 10),
    ('Same message again and again', '{chat,private}',
        '[{"if": {"type": "repeat", "count": 3, "seconds": 30}, "then": [{"do": {"type": "block"}}]}]', 20),
    ('Writing too fast', '{chat,private}', '[{"if": {"type": "flood", "count": 5, "seconds": 5}, "then": [
        {"do": {"type": "block"}}, {"do": {"type": "slow", "seconds": 3, "minutes": 2}}]}]', 30),
    ('Writing in capitals', '{chat,private}',
        '[{"if": {"type": "caps", "percent": 70, "count": 8}, "then": [{"do": {"type": "warn"}}]}]', 40),
    ('Links from new players', '{chat,private,sign}', '[{"if": {"type": "all", "of": [
        {"type": "links"}, {"type": "playtime", "hours": 2, "below": true}]}, "then": [{"do": {"type": "block"}}]}]', 50);

-- Every time a rule did something or counted, also in test mode, as evidence and to see which rules are too strict.
CREATE TABLE panoptes_hits (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at TIMESTAMPTZ NOT NULL,
    player_uuid UUID        NOT NULL REFERENCES players (uuid),
    server_id   BIGINT REFERENCES servers (id),
    rule_id     BIGINT REFERENCES panoptes_rules (id) ON DELETE SET NULL,
    rule_name   TEXT        NOT NULL,
    trigger     TEXT        NOT NULL,
    text        TEXT,
    -- The check of a flag, the category of a report or the name of a command.
    detail      TEXT,
    test_mode   BOOLEAN     NOT NULL,
    -- The actions the rule reached; in test mode, what it would have done.
    actions     JSONB       NOT NULL DEFAULT '[]',
    -- Whether the rule's count went up, or started over; the counts follow players through the network.
    counted     BOOLEAN     NOT NULL DEFAULT false,
    reset       BOOLEAN     NOT NULL DEFAULT false,
    case_id     BIGINT REFERENCES cases (id)
);
CREATE INDEX panoptes_hits_player_idx ON panoptes_hits (player_uuid, occurred_at);
CREATE INDEX panoptes_hits_rule_idx ON panoptes_hits (rule_id, occurred_at);

-- Panoptes punishes on its own: its cases are opened and closed at once, its punishments have no issuer.
ALTER TABLE cases DROP CONSTRAINT cases_origin_check;
ALTER TABLE cases ADD CONSTRAINT cases_origin_check
    CHECK (origin IN ('REPORT', 'FLAGS', 'SECURITY_BAN', 'STAFF', 'PANOPTES'));
ALTER TABLE punishments DROP CONSTRAINT punishments_source_check;
ALTER TABLE punishments ADD CONSTRAINT punishments_source_check
    CHECK (source IN ('CONSOLE', 'INGAME', 'EMERGENCY', 'PANOPTES'));

-- Admins may set up Panoptes, but not let it run console commands; Managers may anyway. Who sees anticheat
-- alerts sees what Panoptes points out, too.
UPDATE staff_roles SET permissions = array_append(permissions, 'panoptes.manage') WHERE name = 'Admin';
UPDATE staff_roles SET permissions = array_append(permissions, 'alerts.panoptes')
WHERE 'alerts.flags' = ANY (permissions);
