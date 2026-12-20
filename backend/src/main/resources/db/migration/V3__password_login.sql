ALTER TABLE users ADD COLUMN password_hash VARCHAR(100);

CREATE UNIQUE INDEX uq_users_email_active
    ON users (lower(email))
    WHERE email IS NOT NULL AND deleted_at IS NULL;
