-- Forgot password: reset sessions live in verification_sessions with purpose password_reset.
ALTER TABLE verification_sessions DROP CONSTRAINT ck_verification_sessions_purpose;
ALTER TABLE verification_sessions ADD CONSTRAINT ck_verification_sessions_purpose
    CHECK (purpose IN ('register', 'staff_profile', 'student_profile', 'password_reset'));
