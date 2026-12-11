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
     * GET /auth/registration-config. Student sign-up always needs the email OTP, so the
     * student email flag is reported as on whatever is stored.
     */
    @Transactional(readOnly = true)
    public PublicRegistrationConfigResponse publicConfig() {
        RegistrationConfig config = get();
        RoleVerificationSettings student = new RoleVerificationSettings(true, config.student().mobile());
        return new PublicRegistrationConfigResponse(student, config.evaluator(), config.applicationAccess(),
                true, student.mobile(), true);
    }
}
