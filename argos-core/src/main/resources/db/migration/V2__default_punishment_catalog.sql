-- Starting catalogue. Levels are ISO-8601 durations (P = days, PT = hours/minutes) or "permanent"; the n-th
-- offence for a reason uses the n-th level, the last level repeats. Warnings have no duration.
INSERT INTO punishment_reasons (code, name, kind, levels, sort_order) VALUES
    ('hacking',            'Hacking',                    'BAN',  '["P30D", "P90D", "permanent"]',        10),
    ('unfair_mods',        'Unfair modifications',       'BAN',  '["P7D", "P30D", "permanent"]',         20),
    ('bug_abuse',          'Bug abuse',                  'BAN',  '["P3D", "P14D", "P60D"]',              30),
    ('griefing',           'Griefing',                   'BAN',  '["P3D", "P14D", "permanent"]',         40),
    ('teaming',            'Teaming',                    'BAN',  '["P1D", "P7D", "P30D"]',               50),
    ('inappropriate_name', 'Inappropriate name or skin', 'BAN',  '["P1D", "P7D", "P30D"]',               60),
    ('ban_evasion',        'Ban evasion',                'BAN',  '["permanent"]',                        70),
    ('insult',             'Insults',                    'MUTE', '["PT1H", "P1D", "P7D", "P30D"]',       110),
    ('spam',               'Spam',                       'MUTE', '["PT30M", "PT6H", "P1D", "P7D"]',      120),
    ('provocation',        'Provocation',                'MUTE', '["PT1H", "PT6H", "P1D"]',              130),
    ('advertising',        'Advertising',                'MUTE', '["P1D", "P7D", "permanent"]',          140),
    ('hate_speech',        'Hate speech',                'MUTE', '["P7D", "P30D", "permanent"]',         150),
    ('warning',            'Warning',                    'WARN', '[]',                                   200);
