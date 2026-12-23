-- Apply to the intended PostgreSQL environment before deploying native Apple authentication.
ALTER TABLE users ADD COLUMN IF NOT EXISTS apple_subject varchar(255);
ALTER TABLE users ADD COLUMN IF NOT EXISTS apple_refresh_token varchar(4096);
CREATE UNIQUE INDEX IF NOT EXISTS users_apple_subject_unique ON users (apple_subject);
