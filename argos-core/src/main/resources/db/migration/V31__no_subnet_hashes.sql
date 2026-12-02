-- Nothing ever read the hash of the subnet, and for whoever gets hold of the IP hash key it would be the easiest way
-- back to an address: there are far fewer networks than addresses, above all with IPv6.
ALTER TABLE ip_hashes DROP COLUMN subnet_hmac;

-- Dropping a column only hides it. An expression as the new value makes PostgreSQL write the table anew, without it.
ALTER TABLE ip_hashes ALTER COLUMN asn TYPE INTEGER USING asn + 0;
