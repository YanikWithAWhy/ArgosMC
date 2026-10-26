-- Whether a server runs standalone (checking logins itself) is decided by its first connection and pinned here, so a
-- game server behind a proxy cannot later claim to be standalone and get the rights of a login server. A new token
-- clears it. NULL: the token was not used yet.
ALTER TABLE servers ADD COLUMN standalone BOOLEAN;
