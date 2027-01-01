package com.challazo.auth.verification;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.challazo.auth.auth.dto.VerificationDue;
import com.challazo.auth.settings.RegistrationConfig;
import com.challazo.auth.settings.RegistrationSettingsService;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRole;

/**
 * The "Verify your account" rule (challazo-backend's verification_due_for). The email is due
 * only when all of these hold:
 * <ul>
 *   <li>the role is student, evaluator, admin or custom (never super_admin);</li>
 *   <li>the Super Admin released the account (verification_required);</li>
 *   <li>the email switch for that role is on;</li>
 *   <li>the email is not verified yet.</li>
 * </ul>
 * Mobile is never due: there is no phone code.
 */
@Component
public class AccountVerification {

    /** The roles that use it. Super Admin never does. */
    public static final Set<UserRole> ROLES =
            EnumSet.of(UserRole.STUDENT, UserRole.EVALUATOR, UserRole.ADMIN, UserRole.CUSTOM);

    private final RegistrationSettingsService settings;

    public AccountVerification(RegistrationSettingsService settings) {
        this.settings = settings;
    }

    public static boolean usesVerification(UserRole role) {
        return role != null && ROLES.contains(role);
    }

    /**
     * What the user must verify now. The switches are read only for a released, unverified
     * account, so mapping a page of users doesn't read them once per user.
     */
    public VerificationDue dueFor(User user) {
        if (!releasedAndUnverified(user)) {
            return VerificationDue.NONE;
        }
        return new VerificationDue(settings.get().emailRequired(user.getRole()), false);
    }

    /** The same rule, with switches already read. */
    public static boolean emailDue(User user, RegistrationConfig config) {
        return releasedAndUnverified(user) && config.emailRequired(user.getRole());
    }

    /** The roles whose email switch is on (the ones a release or the counts look at). */
    public static List<UserRole> rolesWithEmailOn(RegistrationConfig config) {
        return ROLES.stream().filter(config::emailRequired).toList();
    }

    private static boolean releasedAndUnverified(User user) {
        return usesVerification(user.getRole()) && user.isVerificationRequired() && !user.isEmailVerified();
    }
}
