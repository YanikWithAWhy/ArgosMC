-- Each level of a catalogue reason names its own kind of punishment, e.g. a warning first, then a mute, then a
-- ban: [{"kind": "WARN"}, {"kind": "MUTE", "duration": "PT6H"}, {"kind": "BAN", "duration": "P7D"}].
UPDATE punishment_reasons r SET levels = CASE
    WHEN r.kind = 'WARN' THEN '[{"kind": "WARN"}]'::jsonb
    ELSE (SELECT jsonb_agg(jsonb_build_object('kind', r.kind, 'duration', l.value) ORDER BY l.position)
          FROM jsonb_array_elements_text(r.levels) WITH ORDINALITY AS l(value, position))
END;
ALTER TABLE punishment_reasons DROP COLUMN kind;

-- A waiting case says what it waits for and until when; afterwards it is back in progress.
ALTER TABLE cases ADD COLUMN waiting_for TEXT;
ALTER TABLE cases ADD COLUMN waiting_until TIMESTAMPTZ;
