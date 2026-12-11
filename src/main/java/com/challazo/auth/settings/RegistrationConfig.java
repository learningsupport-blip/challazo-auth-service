package com.challazo.auth.settings;

import com.challazo.auth.user.UserRole;

/**
 * Which verification each kind of account must pass (challazo-backend's registration
 * settings). application_access covers Admin and custom-role staff.
 */
public record RegistrationConfig(
        RoleVerificationSettings student,
        RoleVerificationSettings evaluator,
        RoleVerificationSettings applicationAccess) {

    /** Email and mobile checks for one kind of account. A missing value means on. */
    public record RoleVerificationSettings(Boolean emailVerificationEnabled, Boolean mobileVerificationEnabled) {

        public static final RoleVerificationSettings BOTH_ON = new RoleVerificationSettings(true, true);

        public boolean email() {
            return !Boolean.FALSE.equals(emailVerificationEnabled);
        }

        public boolean mobile() {
            return !Boolean.FALSE.equals(mobileVerificationEnabled);
        }

        RoleVerificationSettings normalized() {
            return new RoleVerificationSettings(email(), mobile());
        }
    }

    /** Fills a missing block with both checks on, as challazo-backend does for a missing document. */
    public RegistrationConfig normalized() {
        return new RegistrationConfig(
                student == null ? RoleVerificationSettings.BOTH_ON : student.normalized(),
                evaluator == null ? RoleVerificationSettings.BOTH_ON : evaluator.normalized(),
                applicationAccess == null ? RoleVerificationSettings.BOTH_ON : applicationAccess.normalized());
    }

    /** The checks for an account role. Super Admin verifies nothing. */
    public RoleVerificationSettings forRole(UserRole role) {
        RegistrationConfig config = normalized();
        return switch (role) {
            case STUDENT -> config.student;
            case EVALUATOR -> config.evaluator;
            case ADMIN, CUSTOM -> config.applicationAccess;
            case SUPER_ADMIN -> new RoleVerificationSettings(false, false);
        };
    }

    /**
     * Whether a channel is enforced for this role. Mobile is never enforced: phone OTP isn't
     * built in this service, so the mobile flags are stored but have no effect.
     */
    public boolean emailRequired(UserRole role) {
        return forRole(role).email();
    }
}
