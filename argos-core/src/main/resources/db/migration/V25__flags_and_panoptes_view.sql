-- Reading anticheat flags and what Panoptes caught gets a permission each. Roles that work on cases keep both, and
-- roles that manage Panoptes keep reading it; a role that only reads cases, such as Supporter, sees neither.
UPDATE staff_roles SET permissions = array_append(permissions, 'flags.view')
WHERE NOT owner AND 'cases.take' = ANY (permissions) AND NOT 'flags.view' = ANY (permissions);

UPDATE staff_roles SET permissions = array_append(permissions, 'panoptes.view')
WHERE NOT owner AND ('cases.take' = ANY (permissions) OR 'panoptes.manage' = ANY (permissions))
  AND NOT 'panoptes.view' = ANY (permissions);
