package com.challazo.auth.auth;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.auth.dto.Emails;
import com.challazo.auth.auth.dto.ForgotPasswordResetRequest;
import com.challazo.auth.auth.dto.ForgotPasswordStartRequest;
import com.challazo.auth.common.AppException;
import com.challazo.auth.otp.VerificationService;
import com.challazo.auth.otp.VerificationSession;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;

/**
 * Forgot password with the email OTP, as in challazo-backend (email only, no phone step):
 * start opens a reset session and sends the code, send-otp / verify-otp work as for sign-up,
 * and reset sets the new password. Works for migrated users with only a Firebase hash or no
 * password at all.
 */
@Service
@Transactional(noRollbackFor = AppException.class)
public class PasswordResetService {

    private final VerificationService verification;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokens;
    private final Clock clock;

    public PasswordResetService(VerificationService verification, UserRepository users,
            PasswordEncoder passwordEncoder, RefreshTokenService refreshTokens, Clock clock) {
        this.verification = verification;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokens = refreshTokens;
        this.clock = clock;
    }

    /**
     * 404 ACCOUNT_NOT_FOUND for an unknown email (the frontend then tries the old login system),
     * 403 ACCOUNT_DISABLED for a disabled account. Returns the session id.
     */
    public UUID start(ForgotPasswordStartRequest request) {
        User user = users.findByEmail(Emails.normalize(request.email())).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "No account found with this email"));
        assertActive(user);
        return verification.startPasswordReset(user.getId(), user.getRole().value(), user.getEmail());
    }

    /**
     * Needs a verified reset session. Saves the password as BCrypt (dropping any Firebase hash),
     * revokes every refresh token and deletes the reset sessions. Returns the user; no login.
     */
    public User reset(ForgotPasswordResetRequest request) {
        VerificationSession session = verification.load(request.sessionId());
        VerificationService.assertPurpose(session, VerificationSession.PURPOSE_PASSWORD_RESET);
        if (!session.isEmailVerified()) {
            throw new AppException(HttpStatus.FORBIDDEN, "NOT_VERIFIED",
                    "Verify your email with the OTP before resetting your password");
        }
        User user = (session.getUserId() == null ? Optional.<User>empty()
                : users.findById(session.getUserId())).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "No account found with this email"));
        if (user.getEmail() == null || !user.getEmail().equalsIgnoreCase(session.getEmail())) {
            // The account's email changed after the code was sent.
            throw new AppException(HttpStatus.FORBIDDEN, "EMAIL_MISMATCH", "Email does not match the verified email");
        }
        assertActive(user);

        user.replacePassword(passwordEncoder.encode(request.newPassword()));
        if (user.getEmailVerifiedAt() == null) {
            user.setEmailVerifiedAt(clock.instant());
        }
        refreshTokens.revokeAll(user.getId());
        verification.deletePasswordResetSessions(user.getId());
        return user;
    }

    private static void assertActive(User user) {
        if (!user.isActive()) {
            throw new AppException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "This account is disabled");
        }
    }
}
