-- Staff roles become data: Managers create roles, order them by rank and give them permissions. The five
-- fixed roles so far become ordinary roles with the permissions they had; Manager is the owner role, which
-- always has every permission and cannot be changed or deleted.
CREATE TABLE staff_roles (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name        TEXT        NOT NULL UNIQUE,
    rank        INTEGER     NOT NULL,                  -- higher is more senior; the owner role is always on top
    permissions TEXT[]      NOT NULL DEFAULT '{}',
    owner       BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Deferred, so moving a role up or down can swap two ranks in one transaction.
    CONSTRAINT staff_roles_rank_unique UNIQUE (rank) DEFERRABLE INITIALLY DEFERRED
);
CREATE UNIQUE INDEX staff_roles_one_owner ON staff_roles (owner) WHERE owner;

INSERT INTO staff_roles (name, rank, permissions, owner) VALUES
    ('Supporter', 10, '{cases.view,alerts.reports,alerts.punishments}', FALSE),
    ('Moderator', 20, '{cases.view,cases.work,players.goto,punish.kick,punish.mute,punish.in_game,'
                      'alerts.reports,alerts.punishments,alerts.flags}', FALSE),
    ('Senior Moderator', 30, '{cases.view,cases.work,cases.assign,cases.decide_security_ban,players.goto,'
                             'punish.kick,punish.mute,punish.in_game,punish.security_ban,punish.permanent,punish.ip,'
                             'punish.revoke,alerts.reports,alerts.punishments,alerts.flags}', FALSE),
    ('Admin', 40, '{cases.view,cases.work,cases.assign,cases.decide_security_ban,score.breakdown,'
                  'players.connections,players.goto,punish.kick,punish.mute,punish.in_game,punish.security_ban,'
                  'punish.permanent,punish.ip,punish.revoke,punish.revoke_any,alerts.reports,alerts.punishments,'
                  'alerts.flags,audit.view}', FALSE),
    ('Manager', 50, '{}', TRUE);

ALTER TABLE staff ADD COLUMN role_id BIGINT REFERENCES staff_roles (id);
UPDATE staff s SET role_id = r.id
FROM staff_roles r
WHERE r.name = CASE s.role
    WHEN 'SUPPORTER' THEN 'Supporter'
    WHEN 'MODERATOR' THEN 'Moderator'
    WHEN 'SENIOR_MODERATOR' THEN 'Senior Moderator'
    WHEN 'ADMIN' THEN 'Admin'
    WHEN 'SENIOR_ADMIN' THEN 'Manager'
END;
ALTER TABLE staff DROP COLUMN role;
-- Permissions belong to roles, not to single staff members.
ALTER TABLE staff DROP COLUMN permissions;

-- A punishment keeps the name and rank its issuer's role had, for the rule that revoking needs a higher rank.
-- The owner role outranks everyone, so its rank is the largest integer.
ALTER TABLE punishments ADD COLUMN issuer_rank INTEGER;
UPDATE punishments SET
    issuer_rank = CASE issuer_role
        WHEN 'SUPPORTER' THEN 10 WHEN 'MODERATOR' THEN 20 WHEN 'SENIOR_MODERATOR' THEN 30
        WHEN 'ADMIN' THEN 40 WHEN 'SENIOR_ADMIN' THEN 2147483647 END,
    issuer_role = CASE issuer_role
        WHEN 'SUPPORTER' THEN 'Supporter' WHEN 'MODERATOR' THEN 'Moderator'
        WHEN 'SENIOR_MODERATOR' THEN 'Senior Moderator' WHEN 'ADMIN' THEN 'Admin'
        WHEN 'SENIOR_ADMIN' THEN 'Manager' ELSE issuer_role END;
