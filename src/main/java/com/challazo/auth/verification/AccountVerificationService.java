package com.challazo.auth.verification;

import java.time.Clock;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.common.AppException;
import com.challazo.auth.otp.VerificationService;
import com.challazo.auth.otp.VerificationSession;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserMapper;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.dto.UserResponse;
import com.challazo.auth.verification.dto.AccountVerificationStartResponse;

/**
 * "Verify your account" for a signed-in user the Super Admin released (challazo-backend's
 * start_account_verification and finish_account_verification, same codes and checks). Loading an
 * expired session deletes it and then throws, so AppException does not roll back.
 */
@Service
@Transactional(noRollbackFor = AppException.class)
public class AccountVerificationService {

    private final UserRepository users;
    private final VerificationService verification;
    private final AccountVerification rule;
    private final UserMapper mapper;
    private final Clock clock;

    public AccountVerificationService(UserRepository users, VerificationService verification,
            AccountVerification rule, UserMapper mapper, Clock clock) {
        this.users = users;
        this.verification = verification;
        this.rule = rule;
        this.mapper = mapper;
        this.clock = clock;
    }

    /**
     * A session for the account's own email. 403 VERIFICATION_NOT_REQUIRED when the role doesn't
     * use it or the account wasn't released; 400 ALREADY_VERIFIED when nothing is due.
     */
    public AccountVerificationStartResponse start(UUID userId) {
        User user = require(userId);
        if (!AccountVerification.usesVerification(user.getRole())) {
            throw new AppException(HttpStatus.FORBIDDEN, "VERIFICATION_NOT_REQUIRED",
                    "This account does not use registration verification");
        }
        if (!user.isVerificationRequired()) {
            throw new AppException(HttpStatus.FORBIDDEN, "VERIFICATION_NOT_REQUIRED",
                    "Verification has not been requested for this account");
        }
        if (!rule.dueFor(user).email()) {
            throw alreadyVerified();
        }
        UUID sessionId = verification.startAccountVerification(user.getId(), user.getRole().value(), user.getEmail());
        return new AccountVerificationStartResponse(sessionId.toString(), user.getEmail(), true);
    }

    /**
     * Saves the verified email and clears verification_required. Checks in challazo-backend's
     * order: 400 PURPOSE_MISMATCH, 403 SESSION_INVALID (another account's session),
     * 400 ALREADY_VERIFIED, 403 NOT_VERIFIED (code not verified, or another email).
     */
    public UserResponse complete(UUID userId, String sessionId) {
        User user = require(userId);
        VerificationSession session = verification.load(sessionId);
        VerificationService.assertPurpose(session, VerificationSession.PURPOSE_ACCOUNT);
        if (!user.getId().equals(session.getUserId())) {
            throw new AppException(HttpStatus.FORBIDDEN, "SESSION_INVALID",
                    "This verification session belongs to another account");
        }
        if (!rule.dueFor(user).email()) {
            throw alreadyVerified();
        }
        if (!session.isEmailVerified() || !user.getEmail().equalsIgnoreCase(session.getEmail())) {
            throw new AppException(HttpStatus.FORBIDDEN, "NOT_VERIFIED", "Email must be verified");
        }
        user.setEmailVerifiedAt(clock.instant());
        user.setVerificationRequired(false);
        verification.delete(session);
        return mapper.toResponse(users.saveAndFlush(user));
    }

    private User require(UUID userId) {
        return (userId == null ? java.util.Optional.<User>empty() : users.findById(userId)).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
    }

    private static AppException alreadyVerified() {
        return new AppException(HttpStatus.BAD_REQUEST, "ALREADY_VERIFIED", "Nothing left to verify");
    }
}
