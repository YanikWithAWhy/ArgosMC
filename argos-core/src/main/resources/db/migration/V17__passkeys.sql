-- Passkeys: staff log in with the fingerprint, face or PIN of their device instead of password and code, and confirm
-- sensitive actions the same way. Only the public key is stored; the private key never leaves the device.
CREATE TABLE console_passkeys (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    staff_uuid    UUID        NOT NULL REFERENCES console_accounts (staff_uuid) ON DELETE CASCADE,
    credential_id BYTEA       NOT NULL UNIQUE,
    -- Attested credential data: the authenticator's model (AAGUID), the credential's ID and its public key.
    credential    BYTEA       NOT NULL,
    sign_count    BIGINT      NOT NULL DEFAULT 0,
    name          TEXT        NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_used_at  TIMESTAMPTZ
);
CREATE INDEX console_passkeys_staff_idx ON console_passkeys (staff_uuid);
