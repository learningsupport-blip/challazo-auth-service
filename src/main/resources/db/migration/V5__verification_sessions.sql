-- Phase 3: email OTP. One row per sign-up or profile session (challazo-backend's
-- verification_sessions). The OTP is stored only as a hash.
CREATE TABLE verification_sessions (
    id               UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    -- register, staff_profile or student_profile
    purpose          VARCHAR(30)  NOT NULL,
    -- student or evaluator for register; the account's role otherwise
    role             VARCHAR(20)  NOT NULL,
    -- The account for profile sessions; empty for sign-up.
    user_id          UUID         REFERENCES users (id) ON DELETE CASCADE,
    email            VARCHAR(320),
    email_verified   BOOLEAN      NOT NULL DEFAULT false,
    code_hash        VARCHAR(64),
    code_expires_at  TIMESTAMPTZ,
    attempts         INTEGER      NOT NULL DEFAULT 0,
    last_sent_at     TIMESTAMPTZ,
    phone            VARCHAR(20),
    expires_at       TIMESTAMPTZ  NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_verification_sessions_purpose
        CHECK (purpose IN ('register', 'staff_profile', 'student_profile'))
);

CREATE INDEX ix_verification_sessions_expires_at ON verification_sessions (expires_at);

CREATE TRIGGER trg_verification_sessions_updated_at BEFORE UPDATE ON verification_sessions
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Every OTP email sent, for the "5 per email per hour" limit.
CREATE TABLE otp_send_log (
    id       BIGINT       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email    VARCHAR(320) NOT NULL,
    sent_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX ix_otp_send_log_email_sent_at ON otp_send_log (email, sent_at);
