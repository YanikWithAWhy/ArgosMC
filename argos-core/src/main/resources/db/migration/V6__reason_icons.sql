-- A small icon per catalogue reason, so staff find reasons at a glance in the verdict. The Console knows the names
-- (those of the Lucide icon set); reasons without an icon, or with one it does not know, get a gavel.
ALTER TABLE punishment_reasons ADD COLUMN icon TEXT;

UPDATE punishment_reasons SET icon = CASE code
    WHEN 'hacking' THEN 'crosshair'
    WHEN 'unfair_mods' THEN 'wrench'
    WHEN 'bug_abuse' THEN 'bug'
    WHEN 'griefing' THEN 'pickaxe'
    WHEN 'teaming' THEN 'users'
    WHEN 'inappropriate_name' THEN 'id-card'
    WHEN 'ban_evasion' THEN 'venetian-mask'
    WHEN 'insult' THEN 'message-square-warning'
    WHEN 'spam' THEN 'messages-square'
    WHEN 'provocation' THEN 'flame'
    WHEN 'advertising' THEN 'megaphone'
    WHEN 'hate_speech' THEN 'octagon-alert'
    WHEN 'warning' THEN 'triangle-alert'
END;
