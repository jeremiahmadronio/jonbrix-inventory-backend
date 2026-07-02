ALTER TABLE roles DROP CONSTRAINT IF EXISTS roles_role_name_key;

CREATE UNIQUE INDEX IF NOT EXISTS ux_roles_non_purged_name
    ON roles (LOWER(TRIM(role_name)))
    WHERE purged_at IS NULL;
