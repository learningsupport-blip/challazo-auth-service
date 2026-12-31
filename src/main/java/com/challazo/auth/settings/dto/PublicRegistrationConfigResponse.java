package com.challazo.auth.settings.dto;

import com.challazo.auth.settings.RegistrationConfig.RoleVerificationSettings;

/**
 * GET /auth/registration-config. The two top-level flags repeat the student flags for older
 * screens; student_signup_email_verification_required is the student email flag.
 */
public record PublicRegistrationConfigResponse(
        RoleVerificationSettings student,
        RoleVerificationSettings evaluator,
        RoleVerificationSettings applicationAccess,
        boolean emailVerificationEnabled,
        boolean mobileVerificationEnabled,
        boolean studentSignupEmailVerificationRequired) {
}
