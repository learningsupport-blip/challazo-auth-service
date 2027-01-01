package com.challazo.auth.otp;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.auth.dto.EmailSendOtpRequest;
import com.challazo.auth.auth.dto.EmailVerifyOtpRequest;
import com.challazo.auth.auth.dto.Emails;
import com.challazo.auth.auth.dto.RegisterStartRequest;
import com.challazo.auth.common.AppException;
import com.challazo.auth.common.Phones;
import com.challazo.auth.user.UserRepository;

/**
 * Sign-up, profile and password reset sessions and the email OTP, ported from challazo-backend's
 * VerificationService:
 * <ul>
 *   <li>A session lives 30 minutes. An expired one is deleted when it is next used.</li>
 *   <li>Codes are 6 digits, stored hashed, valid 10 minutes, 5 wrong tries.</li>
 *   <li>60 seconds between sends, at most 5 sends per email per hour.</li>
 *   <li>Changing the email on a session clears its verification.</li>
 * </ul>
 * Methods write and then throw (attempt counts, expired sessions), so AppException does not
 * roll the transaction back.
 */
@Service
@Transactional(noRollbackFor = AppException.class)
public class VerificationService {

    public static final Duration SESSION_TTL = Duration.ofMinutes(30);
    public static final Duration OTP_TTL = Duration.ofMinutes(10);
    public static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    public static final Duration RATE_WINDOW = Duration.ofHours(1);
    public static final int MAX_VERIFY_ATTEMPTS = 5;
    public static final int MAX_SENDS_PER_EMAIL_PER_HOUR = 5;

    private final VerificationSessionRepository sessions;
    private final UserRepository users;
    private final OtpSendLog sendLog;
    private final OtpCodes codes;
    private final EmailSender emailSender;
    private final Clock clock;

    public VerificationService(VerificationSessionRepository sessions, UserRepository users, OtpSendLog sendLog,
            OtpCodes codes, EmailSender emailSender, Clock clock) {
        this.sessions = sessions;
        this.users = users;
        this.sendLog = sendLog;
        this.codes = codes;
        this.emailSender = emailSender;
        this.clock = clock;
    }

    /** POST /auth/register/start: a new session, or add/change identifiers on an existing one. */
    public UUID start(RegisterStartRequest request) {
        String email = Emails.normalize(request.email());
        String phone = Emails.clean(request.mobileNumber()) == null
                ? null : Phones.tenDigits(request.mobileNumber(), "mobile_number");
        String role = request.role() == null ? null : request.role().value();

        if (Emails.clean(request.sessionId()) != null) {
            return merge(request.sessionId(), email, phone, role);
        }
        assertIdentifiersAvailable(email, phone);
        VerificationSession session = new VerificationSession(VerificationSession.PURPOSE_REGISTER,
                request.roleOrDefault().value(), null, email, phone, now().plus(SESSION_TTL));
        return sessions.save(session).getId();
    }

    private UUID merge(String sessionId, String email, String phone, String role) {
        VerificationSession session = load(sessionId);
        assertPurpose(session, VerificationSession.PURPOSE_REGISTER);
        if (role != null && !role.equals(session.getRole())) {
            throw new AppException(HttpStatus.BAD_REQUEST, "ROLE_MISMATCH",
                    "Registration role does not match this verification session");
        }
        if (email != null && !email.equals(session.getEmail())) {
            assertIdentifiersAvailable(email, null);
            session.setEmail(email);
            session.resetEmailVerification();
        }
        if (phone != null && !phone.equals(session.getPhone())) {
            assertIdentifiersAvailable(null, phone);
            session.setPhone(phone);
        }
        return session.getId();
    }

    /** POST /auth/email/send-otp. */
    public void sendEmailOtp(EmailSendOtpRequest request) {
        VerificationSession session = load(request.sessionId());
        String email = Emails.normalize(request.email());
        if (session.getEmail() == null || !session.getEmail().equals(email)) {
            throw new AppException(HttpStatus.BAD_REQUEST, "EMAIL_MISMATCH",
                    "Email does not match this verification session");
        }
        // The Nxtwave rule is for evaluator sign-up; an existing evaluator can still reset their
        // password or verify the email of their account.
        if ("evaluator".equals(session.getRole()) && !isPasswordReset(session) && !isAccountVerification(session)
                && !Emails.isNxtwave(email)) {
            throw AppException.validation(
                    "email: Evaluator email must be a Nxtwave address (" + Emails.NXTWAVE_DOMAIN + ")");
        }
        if (session.isEmailVerified()) {
            throw new AppException(HttpStatus.BAD_REQUEST, "ALREADY_VERIFIED", "Email is already verified");
        }

        Instant now = now();
        assertSendAllowed(email, session.getLastSentAt(), now);
        deliver(session, email, now);
    }

    /**
     * POST /auth/forgot-password/start: a password reset session for the account, with the code
     * sent straight away. The same limits as send-otp apply; the 60 seconds count from the last
     * code sent to this email, so calling start again does not get around them. Earlier reset
     * sessions of the account are deleted.
     */
    public UUID startPasswordReset(UUID userId, String role, String email) {
        Instant now = now();
        assertSendAllowed(email, sendLog.lastSentAt(email), now);
        sessions.deleteForUserAndPurpose(userId, VerificationSession.PURPOSE_PASSWORD_RESET);
        VerificationSession session = sessions.save(new VerificationSession(VerificationSession.PURPOSE_PASSWORD_RESET,
                role, userId, email, null, now.plus(SESSION_TTL)));
        try {
            deliver(session, email, now);
        } catch (AppException e) {
            // The client never gets this session's id, so don't keep it.
            sessions.delete(session);
            throw e;
        }
        return session.getId();
    }

    /** Deletes all of the account's password reset sessions. */
    public void deletePasswordResetSessions(UUID userId) {
        sessions.deleteForUserAndPurpose(userId, VerificationSession.PURPOSE_PASSWORD_RESET);
    }

    /** 429 RATE_LIMITED (5 per email per hour) or 429 RESEND_COOLDOWN (60 seconds). */
    private void assertSendAllowed(String email, Instant lastSentAt, Instant now) {
        if (sendLog.countSince(email, now.minus(RATE_WINDOW)) >= MAX_SENDS_PER_EMAIL_PER_HOUR) {
            throw new AppException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many verification requests. Try again later.");
        }
        if (lastSentAt != null) {
            Duration elapsed = Duration.between(lastSentAt, now);
            if (elapsed.compareTo(RESEND_COOLDOWN) < 0) {
                long wait = RESEND_COOLDOWN.minus(elapsed).toSeconds() + 1;
                throw new AppException(HttpStatus.TOO_MANY_REQUESTS, "RESEND_COOLDOWN",
                        "Wait " + wait + " seconds before requesting another code");
            }
        }
    }

    /** A new code: emailed (reset sessions get the reset email), logged, and stored hashed on the session. */
    private void deliver(VerificationSession session, String email, Instant now) {
        String code = codes.generate();
        if (isPasswordReset(session)) {
            emailSender.sendPasswordResetCode(email, code);
        } else {
            emailSender.sendVerificationCode(email, code);
        }
        sendLog.record(email, now);
        session.setCodeHash(codes.hash(code));
        session.setCodeExpiresAt(now.plus(OTP_TTL));
        session.setAttempts(0);
        session.setLastSentAt(now);
    }

    private static boolean isPasswordReset(VerificationSession session) {
        return VerificationSession.PURPOSE_PASSWORD_RESET.equals(session.getPurpose());
    }

    private static boolean isAccountVerification(VerificationSession session) {
        return VerificationSession.PURPOSE_ACCOUNT.equals(session.getPurpose());
    }

    /**
     * POST /auth/verification/start: an account verification session for the account's own email.
     * No code is sent here; the user calls send-otp and verify-otp with it, under the usual
     * limits. Earlier account verification sessions of the account are deleted.
     */
    public UUID startAccountVerification(UUID userId, String role, String email) {
        sessions.deleteForUserAndPurpose(userId, VerificationSession.PURPOSE_ACCOUNT);
        return sessions.save(new VerificationSession(VerificationSession.PURPOSE_ACCOUNT, role, userId, email, null,
                now().plus(SESSION_TTL))).getId();
    }

    /** POST /auth/email/verify-otp. Verifying an already verified session is a no-op. */
    public void verifyEmailOtp(EmailVerifyOtpRequest request) {
        VerificationSession session = load(request.sessionId());
        if (session.isEmailVerified()) {
            return;
        }
        if (session.getCodeHash() == null || session.getCodeExpiresAt() == null) {
            throw new AppException(HttpStatus.BAD_REQUEST, "NO_CODE", "No verification code has been sent");
        }
        if (session.getCodeExpiresAt().isBefore(now())) {
            session.clearCode();
            throw new AppException(HttpStatus.BAD_REQUEST, "EXPIRED", "Verification code has expired");
        }
        if (session.getAttempts() >= MAX_VERIFY_ATTEMPTS) {
            session.clearCode();
            throw tooManyAttempts();
        }
        if (!codes.matches(request.code().strip(), session.getCodeHash())) {
            int attempts = session.getAttempts() + 1;
            session.setAttempts(attempts);
            if (attempts >= MAX_VERIFY_ATTEMPTS) {
                session.clearCode();
                throw tooManyAttempts();
            }
            throw new AppException(HttpStatus.BAD_REQUEST, "INVALID_CODE", "Invalid verification code");
        }
        session.setEmailVerified(true);
        session.clearCode();
        session.setAttempts(0);
    }

    /** A first-login profile session (staff or student) for a signed-in user. */
    public UUID startProfileSession(String purpose, String role, UUID userId, String email, String phone,
            boolean emailVerified) {
        VerificationSession session = new VerificationSession(purpose, role, userId, email, phone,
                now().plus(SESSION_TTL));
        session.setEmailVerified(emailVerified);
        return sessions.save(session).getId();
    }

    /** The session, or 404 SESSION_NOT_FOUND. An expired one is deleted and gives 400 SESSION_EXPIRED. */
    public VerificationSession load(String sessionId) {
        UUID id = parseId(sessionId);
        VerificationSession session = id == null ? null : sessions.findById(id).orElse(null);
        if (session == null) {
            throw new AppException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Verification session not found");
        }
        if (session.getExpiresAt().isBefore(now())) {
            sessions.delete(session);
            sessions.flush();
            throw new AppException(HttpStatus.BAD_REQUEST, "SESSION_EXPIRED", "Verification session has expired");
        }
        return session;
    }

    public void delete(VerificationSession session) {
        sessions.delete(session);
    }

    public static void assertPurpose(VerificationSession session, String expected) {
        if (!Objects.equals(session.getPurpose(), expected)) {
            throw new AppException(HttpStatus.BAD_REQUEST, "PURPOSE_MISMATCH",
                    "This verification session cannot be used for this action");
        }
    }

    public static void assertRole(VerificationSession session, String expected) {
        if (!Objects.equals(session.getRole(), expected)) {
            throw new AppException(HttpStatus.BAD_REQUEST, "ROLE_MISMATCH",
                    "This verification session is for " + session.getRole() + " registration, not " + expected);
        }
    }

    /** 409 EMAIL_TAKEN / PHONE_TAKEN. */
    public void assertIdentifiersAvailable(String email, String phone) {
        if (email != null && users.existsByEmail(email)) {
            throw new AppException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "An account with this email already exists");
        }
        if (phone != null && isPhoneTaken(phone, null)) {
            throw new AppException(HttpStatus.CONFLICT, "PHONE_TAKEN",
                    "An account with this mobile number already exists");
        }
    }

    /** Whether another account (not {@code exceptUserId}) has this number. */
    public boolean isPhoneTaken(String phone, UUID exceptUserId) {
        if (users.findByMobileNo(phone).filter(u -> !u.getId().equals(exceptUserId)).isPresent()) {
            return true;
        }
        // Numbers saved before the 10-digit rule may be stored as +91XXXXXXXXXX.
        return users.findByMobileNo("+91" + phone).filter(u -> !u.getId().equals(exceptUserId)).isPresent();
    }

    private Instant now() {
        return clock.instant();
    }

    private static AppException tooManyAttempts() {
        return new AppException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS",
                "Too many incorrect attempts. Request a new code.");
    }

    private static UUID parseId(String value) {
        try {
            return value == null ? null : UUID.fromString(value.strip());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
