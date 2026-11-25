ALTER TABLE users ADD COLUMN username VARCHAR(64);
ALTER TABLE users ADD COLUMN password_hash VARCHAR(160);
ALTER TABLE users ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT TRUE;

CREATE UNIQUE INDEX uk_users_username ON users(username) WHERE username IS NOT NULL;

ALTER TABLE access_tokens ADD COLUMN expires_at TIMESTAMPTZ;

-- Existing bearer links and browser cookies must not bypass password login.
UPDATE access_tokens
SET revoked_at = COALESCE(revoked_at, now())
WHERE revoked_at IS NULL;
