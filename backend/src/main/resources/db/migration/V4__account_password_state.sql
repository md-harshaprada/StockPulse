ALTER TABLE account
    ADD COLUMN password_change_required boolean NOT NULL DEFAULT false,
    ADD COLUMN credential_version uuid NOT NULL DEFAULT gen_random_uuid();

UPDATE account SET password_change_required = true WHERE role = 'STAFF';
