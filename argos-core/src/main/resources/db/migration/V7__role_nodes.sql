-- Roles can come from permission nodes such as argos.role.moderator, given out with the permission plugin on the
-- proxy. Each role except Manager has the part after argos.role.; wildcard-probe is reserved for detecting
-- wildcard permissions and can never be a role's node.
ALTER TABLE staff_roles ADD COLUMN node TEXT;
UPDATE staff_roles SET node = trim(BOTH '_' FROM regexp_replace(lower(name), '[^a-z0-9]+', '_', 'g'))
WHERE NOT owner;
CREATE UNIQUE INDEX staff_roles_node ON staff_roles (node) WHERE node IS NOT NULL;
ALTER TABLE staff_roles ADD CONSTRAINT staff_roles_node_format
    CHECK (node IS NULL OR (node ~ '^[a-z0-9_-]{1,32}$' AND node <> 'wildcard-probe'));

-- When the proxy last confirmed a staff member's role while they were online. With roles from nodes, the Console
-- only lets in staff whose role was confirmed recently.
ALTER TABLE staff ADD COLUMN confirmed_at TIMESTAMPTZ;

-- A higher role someone got through nodes waits here until a Manager confirms it. A declined request stays, so the
-- same role is not asked for again at every login.
CREATE TABLE staff_role_requests (
    player_uuid  UUID PRIMARY KEY REFERENCES players (uuid),
    role_id      BIGINT      NOT NULL REFERENCES staff_roles (id) ON DELETE CASCADE,
    status       TEXT        NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'DECLINED')),
    server       TEXT,
    requested_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    decided_by   UUID REFERENCES staff (uuid),
    decided_at   TIMESTAMPTZ
);

-- Networks that already gave out roles in the Console keep doing so; new ones start with roles from nodes.
INSERT INTO core_settings (key, value)
SELECT 'role_source', '{"mode": "CONSOLE"}'::jsonb
WHERE EXISTS (SELECT 1 FROM staff s JOIN staff_roles r ON r.id = s.role_id WHERE s.status = 'ACTIVE' AND NOT r.owner);
