package com.challazo.auth.settings.dto;

import com.challazo.auth.settings.RegistrationConfig;
import com.challazo.auth.settings.RegistrationConfig.RoleVerificationSettings;

/**
 * The flags, the student flags repeated at the top for older screens, and the "Verify your
 * account" counters: pending_count (waiting to be released), released_count (released, not yet
 * verified) and released_now (released by this call).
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

    public static RegistrationStatusResponse of(RegistrationConfig config, long pendingCount, long releasedCount,
            int releasedNow) {
        return new RegistrationStatusResponse(config.student(), config.evaluator(), config.applicationAccess(),
                config.student().email(), config.student().mobile(), Math.toIntExact(pendingCount),
                Math.toIntExact(releasedCount), releasedNow);
    }
}
