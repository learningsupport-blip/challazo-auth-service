-- "Verify your account" for existing users (challazo-backend's release flow, moved here).
-- verification_required: the Super Admin released this account; login asks it to verify its email.
ALTER TABLE users
    ADD COLUMN verification_required    BOOLEAN      NOT NULL DEFAULT false,
    ADD COLUMN verification_released_at TIMESTAMPTZ  NULL,
    ADD COLUMN verification_released_by VARCHAR(320) NULL;

-- Release picks the oldest waiting accounts first.
CREATE INDEX ix_users_verification_waiting ON users (created_at, id)
    WHERE verification_required = false AND email_verified_at IS NULL;

-- The account verification session (POST /auth/verification/start).
ALTER TABLE verification_sessions DROP CONSTRAINT ck_verification_sessions_purpose;
ALTER TABLE verification_sessions ADD CONSTRAINT ck_verification_sessions_purpose
    CHECK (purpose IN ('register', 'staff_profile', 'student_profile', 'password_reset', 'account_verification'));
