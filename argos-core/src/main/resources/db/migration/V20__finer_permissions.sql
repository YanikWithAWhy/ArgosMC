-- The permissions that held several things are split, and every role keeps what it could do: cases.work becomes
-- taking, holding, deciding, notes and evidence; cases.assign keeps handing cases on and gains taking over and
-- removing others' evidence; cases.view gains replays in game and the moment around an entry. Changing other staff's
-- verdicts is new and goes to nobody; the owner role has every permission anyway.
UPDATE staff_roles
SET permissions = array_remove(permissions, 'cases.work')
    || '{cases.take,cases.hold,cases.decide,notes.write,evidence.add}'::text[]
WHERE 'cases.work' = ANY (permissions);

UPDATE staff_roles SET permissions = permissions || '{cases.take_over,evidence.remove_any}'::text[]
WHERE 'cases.assign' = ANY (permissions);

UPDATE staff_roles SET permissions = permissions || '{blackbox.watch,players.moment}'::text[]
WHERE 'cases.view' = ANY (permissions);

-- How a role's permissions are weighed where ranks or timing matter; empty means the rules Argos always had.
ALTER TABLE staff_roles ADD COLUMN rules JSONB NOT NULL DEFAULT '{}'::jsonb;
