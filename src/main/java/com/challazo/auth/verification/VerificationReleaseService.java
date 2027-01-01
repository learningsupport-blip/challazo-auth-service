package com.challazo.auth.verification;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.auth.dto.Emails;
import com.challazo.auth.common.AppException;
import com.challazo.auth.settings.RegistrationConfig;
import com.challazo.auth.settings.RegistrationSettingsService;
import com.challazo.auth.settings.dto.RegistrationStatusResponse;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * The Super Admin's "send verification to users" (challazo-backend's release_verification and
 * _verification_queues). An account counts when its role uses verification, the email switch
 * for that role is on and its email is not verified:
 * <ul>
 *   <li>waiting: verification_required is false (pending_count);</li>
 *   <li>released: verification_required is true (released_count).</li>
 * </ul>
 * Releasing sends no email: the user verifies from the popup at their next login.
 */
@Service
@Transactional
public class VerificationReleaseService {

    public static final int MAX_BATCH = 500;

    private final UserRepository users;
    private final RegistrationSettingsService settings;
    private final Clock clock;

    public VerificationReleaseService(UserRepository users, RegistrationSettingsService settings, Clock clock) {
        this.users = users;
        this.settings = settings;
        this.clock = clock;
    }

    /** The stored switches with the counts; released_now is 0. */
    @Transactional(readOnly = true)
    public RegistrationStatusResponse status() {
        return status(settings.get(), 0);
    }

    /** The counts for these switches (the ones just saved). */
    @Transactional(readOnly = true)
    public RegistrationStatusResponse status(RegistrationConfig config) {
        return status(config, 0);
    }

    /**
     * Marks the oldest {@code batchSize} waiting accounts (created_at, then id) so their next
     * login asks them to verify. 400 INVALID_BATCH_SIZE outside 1–500; 400 EMAIL_VERIFICATION_OFF
     * when no role has the email switch on.
     */
    public RegistrationStatusResponse release(int batchSize, String releasedBy) {
        if (batchSize < 1 || batchSize > MAX_BATCH) {
            throw new AppException(HttpStatus.BAD_REQUEST, "INVALID_BATCH_SIZE",
                    "batch_size must be between 1 and " + MAX_BATCH);
        }
        RegistrationConfig config = settings.get();
        List<UserRole> roles = AccountVerification.rolesWithEmailOn(config);
        if (roles.isEmpty()) {
            throw new AppException(HttpStatus.BAD_REQUEST, "EMAIL_VERIFICATION_OFF",
                    "Turn email verification on before sending it to users");
        }
        List<UUID> batch = users.findVerificationWaitingIds(roles, PageRequest.of(0, batchSize));
        int released = batch.isEmpty() ? 0 : users.releaseVerification(batch, clock.instant(), releasedBy.strip());
        return status(config, released);
    }

    /**
     * One-time copy of the accounts challazo-backend already released: each known email whose
     * address is not verified gets verification_required true (released_at/by are left empty:
     * challazo-backend kept those). Emails match case-insensitively and repeats count once;
     * unknown ones come back in not_found, trimmed and lower-case. updated counts the known,
     * unverified accounts (already-marked ones included).
     */
    public CopyResult markRequired(List<String> emails) {
        Set<String> wanted = new LinkedHashSet<>();
        for (String email : emails) {
            String normalized = Emails.normalize(email);
            if (normalized != null) {
                wanted.add(normalized);
            }
        }
        List<User> found = wanted.isEmpty() ? List.of() : users.findAllByEmailsIgnoringCase(wanted);
        Set<String> foundEmails = new LinkedHashSet<>();
        int updated = 0;
        for (User user : found) {
            foundEmails.add(user.getEmail().toLowerCase());
            if (!user.isEmailVerified()) {
                user.setVerificationRequired(true);
                updated++;
            }
        }
        users.flush();
        List<String> notFound = new ArrayList<>();
        for (String email : wanted) {
            if (!foundEmails.contains(email)) {
                notFound.add(email);
            }
        }
        return new CopyResult(updated, notFound);
    }

    public record CopyResult(int updated, List<String> notFound) {
    }

    private RegistrationStatusResponse status(RegistrationConfig config, int releasedNow) {
        List<UserRole> roles = AccountVerification.rolesWithEmailOn(config);
        long waiting = roles.isEmpty() ? 0
                : users.countByRoleInAndEmailVerifiedAtIsNullAndVerificationRequired(roles, false);
        long released = roles.isEmpty() ? 0
                : users.countByRoleInAndEmailVerifiedAtIsNullAndVerificationRequired(roles, true);
        return RegistrationStatusResponse.of(config, waiting, released, releasedNow);
    }
}
