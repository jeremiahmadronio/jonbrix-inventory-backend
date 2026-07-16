CREATE TABLE IF NOT EXISTS password_reset_codes (
    reset_id               BIGSERIAL PRIMARY KEY,
    user_id                BIGINT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    code_hash              VARCHAR(255) NOT NULL,
    expires_at             TIMESTAMPTZ NOT NULL,
    attempts               INT NOT NULL DEFAULT 0,
    used_at                TIMESTAMPTZ,
    reset_token_hash       VARCHAR(255),
    reset_token_expires_at TIMESTAMPTZ,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_password_reset_codes_user_active
    ON password_reset_codes (user_id, created_at DESC)
    WHERE used_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_password_reset_codes_token
    ON password_reset_codes (reset_token_hash)
    WHERE reset_token_hash IS NOT NULL AND used_at IS NULL;
