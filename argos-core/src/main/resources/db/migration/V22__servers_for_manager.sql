-- A server's token speaks for that server, so adding servers and handing out tokens is for Manager only, like
-- managing staff. Roles that were given it lose it; Manager keeps it as the owner role.
UPDATE staff_roles SET permissions = array_remove(permissions, 'servers.manage')
WHERE NOT owner AND 'servers.manage' = ANY (permissions);
