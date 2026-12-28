package com.challazo.auth.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.TestEmailSender;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** Forgot password: start, the shared email OTP endpoints, and reset. */
@IntegrationTest
class PasswordResetTest {

    static final String NEW_PASSWORD = "NewPassw0rd!";
    // The firebase/scrypt sample account; the test config has its hash parameters.
    static final String FIREBASE_SALT = "42xEC+ixf3L2lw==";
    static final String FIREBASE_HASH =
            "lSrfV15cpx95/sZS2W9c9Kp6i/LVgQNDNC/qzrCnh1SAyZvqmZqAjTdn3aoItz+VHjoZilo78198JAdRuid5lQ==";

    @Autowired
    MockMvc mvc;

    @Autowired
    TestEmailSender mail;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManager em;

    SignupSteps steps;
    TestAccounts accounts;

    @BeforeEach
    void setUp() {
        steps = new SignupSteps(mvc, mail);
        accounts = new TestAccounts(mvc, users, passwordEncoder);
    }

    ResultActions start(String email) throws Exception {
        return steps.post("/auth/forgot-password/start", "{\"email\":\"%s\"}".formatted(email));
    }

    String startOk(String email) throws Exception {
        String body = start(email).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.session_id");
    }

    /** start and verify-otp with the emailed code. */
    String verifiedResetSession(String email) throws Exception {
        String sessionId = startOk(email);
        steps.verifyOtp(sessionId, mail.lastCode(email)).andExpect(status().isOk());
        return sessionId;
    }

    ResultActions reset(String sessionId, String password, String confirm) throws Exception {
        return steps.post("/auth/forgot-password/reset", """
                {"session_id":"%s","new_password":"%s","confirm_password":"%s"}"""
                .formatted(sessionId, password, confirm));
    }

    ResultActions login(String email, String password) throws Exception {
        return steps.post("/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
    }

    Map<String, Object> passwordColumns(UUID id) {
        em.flush();
        return jdbc.queryForMap(
                "SELECT password_hash, firebase_password_hash, firebase_salt FROM users WHERE id = ?", id);
    }

    int sessionCount(String sessionId) {
        em.flush();
        return jdbc.queryForObject("SELECT count(*) FROM verification_sessions WHERE id = ?::uuid",
                Integer.class, sessionId);
    }

    /** Moves the last code sent to this email (and on its sessions) 61 seconds back, past the cooldown. */
    void pastCooldown(String email) {
        em.flush();
        jdbc.update("UPDATE otp_send_log SET sent_at = sent_at - interval '61 seconds' WHERE email = ?", email);
        jdbc.update("UPDATE verification_sessions SET last_sent_at = last_sent_at - interval '61 seconds'"
                + " WHERE email = ?", email);
        em.clear();
    }

    @Test
    void resetFlowSetsTheNewPasswordAndSignsOutEverywhere() throws Exception {
        User user = accounts.create("forgot@example.com", UserRole.STUDENT);
        Cookie oldRefresh = TestAccounts.refreshCookie(accounts.loginResult("forgot@example.com", TestAccounts.PASSWORD));

        String body = start("Forgot@Example.COM")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Verification code sent to your email"))
                .andReturn().getResponse().getContentAsString();
        String sessionId = JsonPath.read(body, "$.session_id");
        assertThat(mail.lastKind("forgot@example.com")).isEqualTo(TestEmailSender.Kind.PASSWORD_RESET);
        em.flush();
        assertThat(jdbc.queryForMap("SELECT purpose, user_id, email FROM verification_sessions WHERE id = ?::uuid",
                sessionId)).containsEntry("purpose", "password_reset")
                .containsEntry("user_id", user.getId())
                .containsEntry("email", "forgot@example.com");

        steps.verifyOtp(sessionId, mail.lastCode("forgot@example.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email_verified").value(true));

        reset(sessionId, NEW_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(content().json("""
                        {"email":"forgot@example.com","message":"Password reset successfully. Please log in."}""",
                        JsonCompareMode.STRICT));

        assertThat(sessionCount(sessionId)).isZero();
        login("forgot@example.com", TestAccounts.PASSWORD).andExpect(status().isUnauthorized());
        login("forgot@example.com", NEW_PASSWORD).andExpect(status().isOk());
        mvc.perform(post("/auth/refresh").cookie(oldRefresh))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_REFRESH_TOKEN"));

        // The session is gone, so it can't be used twice.
        reset(sessionId, "Another1!", "Another1!")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("SESSION_NOT_FOUND"));
    }

    @Test
    void importedUserWithFirebaseHashGetsBcrypt() throws Exception {
        User user = new User("fb-reset@example.com", null, "Migrated", "Student", UserRole.STUDENT);
        user.setFirebasePassword(FIREBASE_HASH, FIREBASE_SALT);
        user.setLegacyUid("fb-" + UUID.randomUUID());
        user.setImportedFromFirebase(true);
        user = users.saveAndFlush(user);

        reset(verifiedResetSession("fb-reset@example.com"), NEW_PASSWORD, NEW_PASSWORD).andExpect(status().isOk());

        Map<String, Object> row = passwordColumns(user.getId());
        assertThat(row.get("firebase_password_hash")).isNull();
        assertThat(row.get("firebase_salt")).isNull();
        assertThat((String) row.get("password_hash")).startsWith("$2");
        assertThat(passwordEncoder.matches(NEW_PASSWORD, (String) row.get("password_hash"))).isTrue();
        login("fb-reset@example.com", "user1password").andExpect(status().isUnauthorized());
        login("fb-reset@example.com", NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void importedUserWithoutAnyPasswordCanSetOne() throws Exception {
        User user = new User("nopass-reset@example.com", null, "Phone", "Only", UserRole.STUDENT);
        user.setLegacyUid("fb-" + UUID.randomUUID());
        user.setImportedFromFirebase(true);
        user = users.saveAndFlush(user);
        login("nopass-reset@example.com", NEW_PASSWORD).andExpect(status().isUnauthorized());

        reset(verifiedResetSession("nopass-reset@example.com"), NEW_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isOk());

        em.flush();
        assertThat(jdbc.queryForObject("SELECT email_verified_at IS NOT NULL FROM users WHERE id = ?",
                Boolean.class, user.getId())).isTrue();
        login("nopass-reset@example.com", NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void unknownEmailIsAccountNotFound() throws Exception {
        start("nobody@example.com")
                .andExpect(status().isNotFound())
                .andExpect(content().json("""
                        {"detail":{"code":"ACCOUNT_NOT_FOUND","message":"No account found with this email"}}""",
                        JsonCompareMode.STRICT));
        assertThat(mail.lastCode("nobody@example.com")).isNull();
    }

    @Test
    void disabledAccountCannotReset() throws Exception {
        User user = accounts.create("disabled-reset@example.com", UserRole.STUDENT);
        user.setActive(false);
        users.saveAndFlush(user);
        start("disabled-reset@example.com")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("ACCOUNT_DISABLED"));

        // Disabled after the code was verified: reset is refused too.
        User other = accounts.create("disabled-later@example.com", UserRole.STUDENT);
        String sessionId = verifiedResetSession("disabled-later@example.com");
        other.setActive(false);
        users.saveAndFlush(other);
        reset(sessionId, NEW_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void resetNeedsAVerifiedSession() throws Exception {
        accounts.create("unverified-reset@example.com", UserRole.STUDENT);
        String sessionId = startOk("unverified-reset@example.com");
        reset(sessionId, NEW_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("NOT_VERIFIED"));
        login("unverified-reset@example.com", TestAccounts.PASSWORD).andExpect(status().isOk());

        reset(UUID.randomUUID().toString(), NEW_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("SESSION_NOT_FOUND"));
    }

    @Test
    void passwordRulesAreTheSignupRules() throws Exception {
        accounts.create("rules-reset@example.com", UserRole.STUDENT);
        String sessionId = verifiedResetSession("rules-reset@example.com");
        reset(sessionId, "weak", "weak")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"));
        reset(sessionId, "NoDigitsHere!", "NoDigitsHere!")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(
                        org.hamcrest.Matchers.containsString("Password must contain at least 1 letter and 1 number")));
        reset(sessionId, NEW_PASSWORD, "Different1!")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(
                        org.hamcrest.Matchers.containsString("Password and confirm password do not match")));
        steps.post("/auth/forgot-password/reset", """
                {"session_id":"%s","new_password":"%s"}""".formatted(sessionId, NEW_PASSWORD))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(
                        org.hamcrest.Matchers.containsString("confirm_password is required")));
        // Nothing changed, and the session still works.
        login("rules-reset@example.com", TestAccounts.PASSWORD).andExpect(status().isOk());
        reset(sessionId, NEW_PASSWORD, NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void signupEndpointsRefuseResetSessions() throws Exception {
        accounts.create("purpose-reset@example.com", UserRole.STUDENT);
        String resetSession = verifiedResetSession("purpose-reset@example.com");

        steps.post("/auth/register/start", """
                {"session_id":"%s","email":"new-signup@example.com"}""".formatted(resetSession))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PURPOSE_MISMATCH"));
        steps.completeStudent(resetSession, "purpose-reset@example.com", false, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PURPOSE_MISMATCH"));
        // A Nxtwave email, or the request fails validation before the session is read.
        steps.completeEvaluator(resetSession, "purpose-reset@nxtwave.co.in", "EMP-PR-1", "9876512345")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PURPOSE_MISMATCH"));
    }

    @Test
    void resetRefusesSignupSessions() throws Exception {
        String signupSession = steps.verifiedSession("signup-only@example.com", "student");
        assertThat(mail.lastKind("signup-only@example.com")).isEqualTo(TestEmailSender.Kind.VERIFICATION);
        reset(signupSession, NEW_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PURPOSE_MISMATCH"));
        assertThat(sessionCount(signupSession)).isOne();
    }

    @Test
    void startAndSendOtpShareTheCooldown() throws Exception {
        accounts.create("cooldown-reset@example.com", UserRole.STUDENT);
        String first = startOk("cooldown-reset@example.com");
        String firstCode = mail.lastCode("cooldown-reset@example.com");

        start("cooldown-reset@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail.code").value("RESEND_COOLDOWN"));
        steps.sendOtp(first, "cooldown-reset@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail.code").value("RESEND_COOLDOWN"));
        steps.sendOtp(first, "other@example.com")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_MISMATCH"));

        pastCooldown("cooldown-reset@example.com");
        steps.sendOtp(first, "cooldown-reset@example.com").andExpect(status().isOk());
        assertThat(mail.lastKind("cooldown-reset@example.com")).isEqualTo(TestEmailSender.Kind.PASSWORD_RESET);
        String resent = mail.lastCode("cooldown-reset@example.com");
        String wrong = resent.equals(firstCode) ? (resent.equals("111111") ? "222222" : "111111") : firstCode;
        steps.verifyOtp(first, wrong)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("INVALID_CODE"));

        // A new start replaces the earlier reset session.
        pastCooldown("cooldown-reset@example.com");
        String second = startOk("cooldown-reset@example.com");
        assertThat(sessionCount(first)).isZero();
        steps.verifyOtp(second, mail.lastCode("cooldown-reset@example.com")).andExpect(status().isOk());
        reset(second, NEW_PASSWORD, NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void fiveCodesPerEmailPerHour() throws Exception {
        accounts.create("busy-reset@example.com", UserRole.STUDENT);
        for (int i = 0; i < 5; i++) {
            jdbc.update("INSERT INTO otp_send_log (email, sent_at) VALUES ('busy-reset@example.com',"
                    + " now() - interval '10 minutes')");
        }
        start("busy-reset@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail.code").value("RATE_LIMITED"));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM verification_sessions WHERE email = ?",
                Integer.class, "busy-reset@example.com")).isZero();
    }

    @Test
    void evaluatorWithoutNxtwaveEmailCanReset() throws Exception {
        accounts.create("old-evaluator@example.com", UserRole.EVALUATOR);
        String sessionId = startOk("old-evaluator@example.com");
        pastCooldown("old-evaluator@example.com");
        steps.sendOtp(sessionId, "old-evaluator@example.com").andExpect(status().isOk());
        steps.verifyOtp(sessionId, mail.lastCode("old-evaluator@example.com")).andExpect(status().isOk());
        reset(sessionId, NEW_PASSWORD, NEW_PASSWORD).andExpect(status().isOk());
        login("old-evaluator@example.com", NEW_PASSWORD).andExpect(status().isOk());
    }
}
