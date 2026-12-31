package com.challazo.auth.settings;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import com.challazo.auth.settings.RegistrationConfig.RoleVerificationSettings;
import com.challazo.auth.settings.dto.PublicRegistrationConfigResponse;

/** Registration verification settings (app_settings key "registration"). */
@Service
public class RegistrationSettingsService {

    static final String KEY = "registration";

    private final AppSettingsRepository settings;
    private final JsonMapper json;

    public RegistrationSettingsService(AppSettingsRepository settings, JsonMapper json) {
        this.settings = settings;
        this.json = json;
    }

    /** The stored flags. A missing row turns every check on, as in challazo-backend. */
    @Transactional(readOnly = true)
    public RegistrationConfig get() {
        return settings.findJson(KEY)
                .map(value -> json.readValue(value, RegistrationConfig.class))
                .orElse(new RegistrationConfig(null, null, null))
                .normalized();
    }

    @Transactional
    public RegistrationConfig save(RegistrationConfig config, UUID updatedBy) {
        RegistrationConfig normalized = config.normalized();
        settings.saveJson(KEY, json.writeValueAsString(normalized), updatedBy);
        return normalized;
    }

    /**
     * GET /auth/registration-config: the stored flags. The top-level flags and
     * student_signup_email_verification_required repeat the student flags.
     */
    @Transactional(readOnly = true)
    public PublicRegistrationConfigResponse publicConfig() {
        RegistrationConfig config = get();
        RoleVerificationSettings student = config.student();
        return new PublicRegistrationConfigResponse(student, config.evaluator(), config.applicationAccess(),
                student.email(), student.mobile(), student.email());
    }
}
