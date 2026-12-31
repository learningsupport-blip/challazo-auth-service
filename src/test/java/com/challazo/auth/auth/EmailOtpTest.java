package com.challazo.auth.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestEmailSender;

/** register/start, send-otp and verify-otp, with challazo-backend's rules and error codes. */
@IntegrationTest
class EmailOtpTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    TestEmailSender mail;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManager em;

    SignupSteps steps;

    @BeforeEach
    void setUp() {
        steps = new SignupSteps(mvc, mail);
    }

    @Test
    void registrationConfigIsPublicAndShowsTheStoredStudentEmailFlag() throws Exception {
        mvc.perform(get("/auth/registration-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.student_signup_email_verification_required").value(true));

        jdbc.update("UPDATE app_settings SET value = jsonb_set(value, '{student,email_verification_enabled}', 'false')"
                + " WHERE key = 'registration'");
        mvc.perform(get("/auth/registration-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.student.mobile_verification_enabled").value(false))
                .andExpect(jsonPath("$.evaluator.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.application_access.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.student_signup_email_verification_required").value(false));
    }

    @Test
    void startCreatesSessionWithNormalizedEmail() throws Exception {
        String sessionId = steps.start("Asha@Example.COM", "student");
        em.flush();
        assertThat(jdbc.queryForObject("SELECT email FROM verification_sessions WHERE id = ?::uuid",
                String.class, sessionId)).isEqualTo("asha@example.com");
        assertThat(jdbc.queryForObject("SELECT role FROM verification_sessions WHERE id = ?::uuid",
                String.class, sessionId)).isEqualTo("student");
    }

    @Test
    void startNeedsEmailOrMobile() throws Exception {
        steps.post("/auth/register/start", "{\"role\":\"student\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"));
    }

    @Test
    void evaluatorMustUseNxtwaveEmail() throws Exception {
        steps.post("/auth/register/start", "{\"email\":\"ravi@gmail.com\",\"role\":\"evaluator\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(org.hamcrest.Matchers.containsString(
                        "Evaluator email must be a Nxtwave address (@nxtwave.co.in)")));
    }

    @Test
    void startRejectsTakenEmailAndPhone() throws Exception {
        jdbc.update("INSERT INTO users (email, password_hash, first_name, role, mobile_no)"
                + " VALUES ('taken@example.com', 'x', 'T', 'student', '9876543210')");
        steps.post("/auth/register/start", "{\"email\":\"taken@example.com\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_TAKEN"))
                .andExpect(jsonPath("$.detail.message").value("An account with this email already exists"));
        steps.post("/auth/register/start", "{\"mobile_number\":\"9876543210\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("PHONE_TAKEN"));
        // A number saved before the 10-digit rule as +91XXXXXXXXXX is still taken.
        jdbc.update("INSERT INTO users (email, password_hash, first_name, role, mobile_no)"
                + " VALUES ('legacy@example.com', 'x', 'L', 'student', '+919876500099')");
        steps.post("/auth/register/start", "{\"mobile_number\":\"9876500099\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("PHONE_TAKEN"));
    }

    @Test
    void invalidMobileIsValidationError() throws Exception {
        steps.post("/auth/register/start", "{\"mobile_number\":\"12\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("mobile_number: Mobile number must be exactly 10 digits"));
    }

    @Test
    void changingEmailOnSessionClearsVerification() throws Exception {
        String sessionId = steps.verifiedSession("first@example.com", "student");
        steps.post("/auth/register/start", """
                {"session_id":"%s","email":"second@example.com"}""".formatted(sessionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session_id").value(sessionId));
        em.flush();
        em.clear();
        assertThat(jdbc.queryForObject("SELECT email_verified FROM verification_sessions WHERE id = ?::uuid",
                Boolean.class, sessionId)).isFalse();
        assertThat(jdbc.queryForObject("SELECT email FROM verification_sessions WHERE id = ?::uuid",
                String.class, sessionId)).isEqualTo("second@example.com");
    }

    @Test
    void sameEmailOnSessionKeepsVerification() throws Exception {
        String sessionId = steps.verifiedSession("same@example.com", "student");
        steps.post("/auth/register/start", """
                {"session_id":"%s","email":"same@example.com"}""".formatted(sessionId))
                .andExpect(status().isOk());
        em.flush();
        assertThat(jdbc.queryForObject("SELECT email_verified FROM verification_sessions WHERE id = ?::uuid",
                Boolean.class, sessionId)).isTrue();
    }

    @Test
    void mergeChecksRoleAndSession() throws Exception {
        String sessionId = steps.start("role@example.com", "student");
        steps.post("/auth/register/start", """
                {"session_id":"%s","email":"role@nxtwave.co.in","role":"evaluator"}""".formatted(sessionId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("ROLE_MISMATCH"))
                .andExpect(jsonPath("$.detail.message").value("Registration role does not match this verification session"));
        steps.post("/auth/register/start", """
                {"session_id":"%s","email":"x@example.com"}""".formatted(UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("SESSION_NOT_FOUND"));
        steps.post("/auth/register/start", "{\"session_id\":\"not-a-uuid\",\"email\":\"x@example.com\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("SESSION_NOT_FOUND"));
    }

    @Test
    void profileSessionCannotBeUsedForSignup() throws Exception {
        String sessionId = steps.start("purpose@example.com", "student");
        em.flush();
        jdbc.update("UPDATE verification_sessions SET purpose = 'staff_profile' WHERE id = ?::uuid", sessionId);
        em.clear();
        steps.post("/auth/register/start", """
                {"session_id":"%s","email":"other@example.com"}""".formatted(sessionId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PURPOSE_MISMATCH"));
    }

    @Test
    void expiredSessionIsDeleted() throws Exception {
        String sessionId = steps.start("old@example.com", "student");
        em.flush();
        jdbc.update("UPDATE verification_sessions SET expires_at = now() - interval '1 minute' WHERE id = ?::uuid",
                sessionId);
        em.clear();
        steps.sendOtp(sessionId, "old@example.com")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("SESSION_EXPIRED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM verification_sessions WHERE id = ?::uuid",
                Integer.class, sessionId)).isZero();
    }

    @Test
    void sendOtpStoresOnlyTheHash() throws Exception {
        String sessionId = steps.start("hash@example.com", "student");
        steps.sendOtp(sessionId, "hash@example.com")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email_verified").value(false))
                .andExpect(jsonPath("$.phone_verified").value(false))
                .andExpect(jsonPath("$.message").value("Verification code sent"));
        em.flush();
        String code = mail.lastCode("hash@example.com");
        assertThat(code).matches("\\d{6}");
        String stored = jdbc.queryForObject("SELECT code_hash FROM verification_sessions WHERE id = ?::uuid",
                String.class, sessionId);
        assertThat(stored).hasSize(64).isNotEqualTo(code);
    }

    @Test
    void sendOtpChecksEmailAndCooldown() throws Exception {
        String sessionId = steps.start("cool@example.com", "student");
        steps.sendOtp(sessionId, "other@example.com")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_MISMATCH"))
                .andExpect(jsonPath("$.detail.message").value("Email does not match this verification session"));
        steps.sendOtp(sessionId, "cool@example.com").andExpect(status().isOk());
        steps.sendOtp(sessionId, "cool@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail.code").value("RESEND_COOLDOWN"))
                .andExpect(jsonPath("$.detail.message").value(
                        org.hamcrest.Matchers.matchesPattern("Wait \\d+ seconds before requesting another code")));
        em.flush();
        jdbc.update("UPDATE verification_sessions SET last_sent_at = now() - interval '61 seconds' WHERE id = ?::uuid",
                sessionId);
        em.clear();
        steps.sendOtp(sessionId, "cool@example.com").andExpect(status().isOk());
    }

    @Test
    void fiveSendsPerEmailPerHour() throws Exception {
        for (int i = 0; i < 5; i++) {
            jdbc.update("INSERT INTO otp_send_log (email, sent_at) VALUES ('busy@example.com', now() - interval '10 minutes')");
        }
        jdbc.update("INSERT INTO otp_send_log (email, sent_at) VALUES ('old@example.com', now() - interval '2 hours')");
        String sessionId = steps.start("busy@example.com", "student");
        steps.sendOtp(sessionId, "busy@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.detail.message").value("Too many verification requests. Try again later."));
    }

    @Test
    void sendOtpWhenAlreadyVerified() throws Exception {
        String sessionId = steps.verifiedSession("done@example.com", "student");
        steps.sendOtp(sessionId, "done@example.com")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("ALREADY_VERIFIED"));
    }

    @Test
    void verifyOtpHappyPathAndRepeat() throws Exception {
        String sessionId = steps.start("ok@example.com", "student");
        steps.sendOtp(sessionId, "ok@example.com").andExpect(status().isOk());
        steps.verifyOtp(sessionId, mail.lastCode("ok@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email_verified").value(true))
                .andExpect(jsonPath("$.message").value("Email verified"));
        steps.verifyOtp(sessionId, "000000").andExpect(status().isOk());
    }

    @Test
    void verifyOtpNeedsSixDigits() throws Exception {
        String sessionId = steps.start("digits@example.com", "student");
        steps.verifyOtp(sessionId, "12ab")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("code: Code must be 6 digits"));
    }

    @Test
    void verifyOtpWithoutCode() throws Exception {
        String sessionId = steps.start("nocode@example.com", "student");
        steps.verifyOtp(sessionId, "123456")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("NO_CODE"));
    }

    @Test
    void expiredCode() throws Exception {
        String sessionId = steps.start("late@example.com", "student");
        steps.sendOtp(sessionId, "late@example.com").andExpect(status().isOk());
        em.flush();
        jdbc.update("UPDATE verification_sessions SET code_expires_at = now() - interval '1 second' WHERE id = ?::uuid",
                sessionId);
        em.clear();
        steps.verifyOtp(sessionId, mail.lastCode("late@example.com"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("EXPIRED"));
        steps.verifyOtp(sessionId, mail.lastCode("late@example.com"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("NO_CODE"));
    }

    @Test
    void fiveWrongCodesClearTheCode() throws Exception {
        String sessionId = steps.start("wrong@example.com", "student");
        steps.sendOtp(sessionId, "wrong@example.com").andExpect(status().isOk());
        String right = mail.lastCode("wrong@example.com");
        String wrong = right.equals("111111") ? "222222" : "111111";
        for (int i = 0; i < 4; i++) {
            steps.verifyOtp(sessionId, wrong)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail.code").value("INVALID_CODE"))
                    .andExpect(jsonPath("$.detail.message").value("Invalid verification code"));
        }
        steps.verifyOtp(sessionId, wrong)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail.code").value("TOO_MANY_ATTEMPTS"));
        steps.verifyOtp(sessionId, right)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("NO_CODE"));
    }

    @Test
    void attemptsAtLimitGiveTooManyAttempts() throws Exception {
        String sessionId = steps.start("limit@example.com", "student");
        steps.sendOtp(sessionId, "limit@example.com").andExpect(status().isOk());
        em.flush();
        jdbc.update("UPDATE verification_sessions SET attempts = 5 WHERE id = ?::uuid", sessionId);
        em.clear();
        steps.verifyOtp(sessionId, mail.lastCode("limit@example.com"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail.code").value("TOO_MANY_ATTEMPTS"));
    }
}
