ALTER TABLE users DROP CONSTRAINT IF EXISTS users_email_key;

CREATE UNIQUE INDEX IF NOT EXISTS ux_users_live_email
    ON users (LOWER(TRIM(email)))
    WHERE email IS NOT NULL AND deleted_at IS NULL AND purged_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS ux_users_live_username
    ON users (LOWER(TRIM(username)))
    WHERE deleted_at IS NULL AND purged_at IS NULL;
