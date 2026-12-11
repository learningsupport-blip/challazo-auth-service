package com.challazo.auth.settings.dto;

import com.challazo.auth.settings.RegistrationConfig;
import com.challazo.auth.settings.RegistrationConfig.RoleVerificationSettings;

/**
 * The flags, the student flags repeated at the top for older screens, and challazo-backend's
 * release counters. Those are always 0: the "ask existing accounts to verify" release flow is
 * not part of this service.
 */
public record RegistrationStatusResponse(
        RoleVerificationSettings student,
        RoleVerificationSettings evaluator,
        RoleVerificationSettings applicationAccess,
        boolean emailVerificationEnabled,
        boolean mobileVerificationEnabled,
        int pendingCount,
        int releasedCount,
        int releasedNow) {

    public static RegistrationStatusResponse of(RegistrationConfig config) {
        return new RegistrationStatusResponse(config.student(), config.evaluator(), config.applicationAccess(),
                config.student().email(), config.student().mobile(), 0, 0, 0);
    }
}
