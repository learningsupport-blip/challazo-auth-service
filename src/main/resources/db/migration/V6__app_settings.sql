-- Phase 3: application settings, one JSON value per key.
CREATE TABLE app_settings (
    key         VARCHAR(80)  PRIMARY KEY,
    value       JSONB        NOT NULL,
    updated_by  UUID         REFERENCES users (id) ON DELETE SET NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TRIGGER trg_app_settings_updated_at BEFORE UPDATE ON app_settings
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Registration verification per kind of account (challazo-backend's app_settings/registration).
-- Email OTP on for everyone. Mobile OTP is off: phone verification isn't built in this service.
INSERT INTO app_settings (key, value) VALUES ('registration', '{
  "student":            {"email_verification_enabled": true, "mobile_verification_enabled": false},
  "evaluator":          {"email_verification_enabled": true, "mobile_verification_enabled": false},
  "application_access": {"email_verification_enabled": true, "mobile_verification_enabled": false}
}');
