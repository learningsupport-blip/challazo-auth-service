package com.challazo.auth.verification;

import static com.challazo.auth.TestAccounts.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.TestEmailSender;
import com.challazo.auth.auth.SignupSteps;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** verification_due and POST /auth/verification/start and /complete ("Verify your account"). */
@IntegrationTest
class AccountVerificationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    TestEmailSender mail;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManager em;

    TestAccounts accounts;
    SignupSteps steps;

    @BeforeEach
    void setUp() {
        accounts = new TestAccounts(mvc, users, passwordEncoder);
        steps = new SignupSteps(mvc, mail);
    }

    /** A user with a verified email; a custom-role one gets a role of its own. */
    User create(String email, UserRole role) {
        if (role != UserRole.CUSTOM) {
            return accounts.create(email, role);
        }
        jdbc.update("INSERT INTO roles (id, name, key) VALUES ('verify-team', 'Verify team', 'verify-team')"
                + " ON CONFLICT (id) DO NOTHING");
        User user = new User(email, passwordEncoder.encode(TestAccounts.PASSWORD), "Test", "custom", UserRole.CUSTOM);
        user.setCustomRoleId("verify-team");
        user.setEmailVerifiedAt(java.time.Instant.now());
        return users.saveAndFlush(user);
    }

    /** An account the Super Admin released, with an unverified email. */
    User released(String email, UserRole role) {
        User user = create(email, role);
        user.setEmailVerifiedAt(null);
        user.setVerificationRequired(true);
        return users.saveAndFlush(user);
    }

    /** Sets one stored email switch: "student", "evaluator" or "application_access". */
    void emailSwitch(String block, boolean on) {
        jdbc.update("UPDATE app_settings SET value = jsonb_set(value, ?::text[], ?::jsonb) WHERE key = 'registration'",
                "{" + block + ",email_verification_enabled}", String.valueOf(on));
    }

    ResultActions me(String token) throws Exception {
        return mvc.perform(get("/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    ResultActions start(String token) throws Exception {
        return mvc.perform(post("/auth/verification/start").header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    ResultActions complete(String token, String sessionId) throws Exception {
        return mvc.perform(post("/auth/verification/complete").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content("{\"session_id\":\"" + sessionId + "\"}"));
    }

    String sessionId(ResultActions started) throws Exception {
        return JsonPath.read(started.andReturn().getResponse().getContentAsString(), "$.session_id");
    }

    /** start, send-otp and verify-otp. Returns the verified session id. */
    String verifiedSession(String token, String email) throws Exception {
        String sessionId = sessionId(start(token).andExpect(status().isOk()));
        steps.sendOtp(sessionId, email).andExpect(status().isOk());
        steps.verifyOtp(sessionId, mail.lastCode(email)).andExpect(status().isOk());
        return sessionId;
    }

    // --- verification_due ---

    @Test
    void dueInLoginRefreshMeAndPatchMe() throws Exception {
        released("due@example.com", UserRole.STUDENT);
        var login = accounts.loginResult("due@example.com", TestAccounts.PASSWORD);
        String body = login.getResponse().getContentAsString();
        assertThat((Boolean) JsonPath.read(body, "$.verification_due.email")).isTrue();
        assertThat((Boolean) JsonPath.read(body, "$.verification_due.mobile")).isFalse();
        String token = JsonPath.read(body, "$.access_token");

        me(token).andExpect(status().isOk())
                .andExpect(jsonPath("$.verification_due.email").value(true))
                .andExpect(jsonPath("$.verification_due.mobile").value(false))
                .andExpect(jsonPath("$.email_verified").value(false));
        mvc.perform(patch("/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"first_name\":\"Due\",\"last_name\":\"User\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verification_due.email").value(true));
        Cookie refresh = TestAccounts.refreshCookie(login);
        mvc.perform(post("/auth/refresh").cookie(refresh))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verification_due.email").value(true));
    }

    @Test
    void dueForEachRoleThatUsesIt() throws Exception {
        released("due-student@example.com", UserRole.STUDENT);
        released("due-eval@nxtwave.co.in", UserRole.EVALUATOR);
        released("due-admin@example.com", UserRole.ADMIN);
        released("due-custom@example.com", UserRole.CUSTOM);
        for (String email : new String[] {"due-student@example.com", "due-eval@nxtwave.co.in",
                "due-admin@example.com", "due-custom@example.com"}) {
            me(accounts.token(email)).andExpect(jsonPath("$.verification_due.email").value(true));
        }
    }

    @Test
    void neverDueForSuperAdmin() throws Exception {
        released("root-due@example.com", UserRole.SUPER_ADMIN);
        String token = accounts.token("root-due@example.com");
        me(token).andExpect(jsonPath("$.verification_due.email").value(false));
        start(token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("VERIFICATION_NOT_REQUIRED"))
                .andExpect(jsonPath("$.detail.message").value("This account does not use registration verification"));
    }

    @Test
    void notDueUntilReleased() throws Exception {
        User user = accounts.create("not-released@example.com", UserRole.STUDENT);
        user.setEmailVerifiedAt(null);
        users.saveAndFlush(user);
        String token = accounts.token("not-released@example.com");
        me(token).andExpect(jsonPath("$.verification_due.email").value(false));
        start(token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("VERIFICATION_NOT_REQUIRED"))
                .andExpect(jsonPath("$.detail.message").value("Verification has not been requested for this account"));
    }

    @Test
    void notDueWhenTheEmailIsVerified() throws Exception {
        User user = accounts.create("verified-released@example.com", UserRole.STUDENT);
        user.setVerificationRequired(true);
        users.saveAndFlush(user);
        String token = accounts.token("verified-released@example.com");
        me(token).andExpect(jsonPath("$.verification_due.email").value(false));
        start(token).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("ALREADY_VERIFIED"));
    }

    @Test
    void notDueWhenTheRolesSwitchIsOff() throws Exception {
        released("switch-student@example.com", UserRole.STUDENT);
        released("switch-admin@example.com", UserRole.ADMIN);
        released("switch-custom@example.com", UserRole.CUSTOM);
        released("switch-eval@nxtwave.co.in", UserRole.EVALUATOR);
        emailSwitch("student", false);
        emailSwitch("application_access", false);

        String student = accounts.token("switch-student@example.com");
        me(student).andExpect(jsonPath("$.verification_due.email").value(false));
        start(student).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail.code").value("ALREADY_VERIFIED"));
        me(accounts.token("switch-admin@example.com")).andExpect(jsonPath("$.verification_due.email").value(false));
        me(accounts.token("switch-custom@example.com")).andExpect(jsonPath("$.verification_due.email").value(false));
        // The evaluator switch is still on.
        me(accounts.token("switch-eval@nxtwave.co.in")).andExpect(jsonPath("$.verification_due.email").value(true));
    }

    // --- start and complete ---

    @Test
    void verifyTheAccount() throws Exception {
        User user = released("verify-me@example.com", UserRole.STUDENT);
        String token = accounts.token("verify-me@example.com");

        String sessionId = sessionId(start(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session_id").isNotEmpty())
                .andExpect(jsonPath("$.email").value("verify-me@example.com"))
                .andExpect(jsonPath("$.email_required").value(true)));
        em.flush();
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT purpose, role, user_id, email, email_verified FROM verification_sessions WHERE id = ?::uuid", sessionId);
        assertThat(row.get("purpose")).isEqualTo("account_verification");
        assertThat(row.get("role")).isEqualTo("student");
        assertThat(row.get("user_id")).isEqualTo(user.getId());
        assertThat(row.get("email_verified")).isEqualTo(false);
        // start sends no email: send-otp does.
        assertThat(mail.lastCode("verify-me@example.com")).isNull();

        steps.sendOtp(sessionId, "verify-me@example.com").andExpect(status().isOk());
        assertThat(mail.lastKind("verify-me@example.com")).isEqualTo(TestEmailSender.Kind.VERIFICATION);
        steps.verifyOtp(sessionId, mail.lastCode("verify-me@example.com")).andExpect(status().isOk());

        complete(token, sessionId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId().toString()))
                .andExpect(jsonPath("$.email").value("verify-me@example.com"))
                .andExpect(jsonPath("$.email_verified").value(true))
                .andExpect(jsonPath("$.verification_due.email").value(false))
                .andExpect(jsonPath("$.verification_due.mobile").value(false));

        em.flush();
        em.clear();
        User saved = users.findById(user.getId()).orElseThrow();
        assertThat(saved.getEmailVerifiedAt()).isNotNull();
        assertThat(saved.isVerificationRequired()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM verification_sessions WHERE id = ?::uuid",
                Integer.class, sessionId)).isZero();
        me(token).andExpect(jsonPath("$.verification_due.email").value(false));
        start(token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("VERIFICATION_NOT_REQUIRED"));
    }

    @Test
    void startAgainReplacesTheEarlierSession() throws Exception {
        released("twice@example.com", UserRole.ADMIN);
        String token = accounts.token("twice@example.com");
        String first = sessionId(start(token).andExpect(status().isOk()));
        String second = sessionId(start(token).andExpect(status().isOk()));
        assertThat(second).isNotEqualTo(first);
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM verification_sessions WHERE id = ?::uuid",
                Integer.class, first)).isZero();
    }

    @Test
    void sendOtpKeepsItsLimits() throws Exception {
        released("limits@example.com", UserRole.STUDENT);
        String sessionId = sessionId(start(accounts.token("limits@example.com")).andExpect(status().isOk()));
        steps.sendOtp(sessionId, "limits@example.com").andExpect(status().isOk());
        steps.sendOtp(sessionId, "limits@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail.code").value("RESEND_COOLDOWN"));
        steps.sendOtp(sessionId, "other@example.com")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_MISMATCH"));
        steps.verifyOtp(sessionId, "000000".equals(mail.lastCode("limits@example.com")) ? "111111" : "000000")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("INVALID_CODE"));
    }

    @Test
    void anEvaluatorOutsideNxtwaveCanStillVerify() throws Exception {
        released("old-eval@gmail.com", UserRole.EVALUATOR);
        String token = accounts.token("old-eval@gmail.com");
        String sessionId = verifiedSession(token, "old-eval@gmail.com");
        complete(token, sessionId).andExpect(status().isOk()).andExpect(jsonPath("$.email_verified").value(true));
    }

    @Test
    void completeNeedsTheVerifiedCode() throws Exception {
        released("unverified-code@example.com", UserRole.STUDENT);
        String token = accounts.token("unverified-code@example.com");
        String sessionId = sessionId(start(token).andExpect(status().isOk()));
        complete(token, sessionId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("NOT_VERIFIED"))
                .andExpect(jsonPath("$.detail.message").value("Email must be verified"));
    }

    @Test
    void completeNeedsTheAccountsEmail() throws Exception {
        released("own-email@example.com", UserRole.STUDENT);
        String token = accounts.token("own-email@example.com");
        String sessionId = verifiedSession(token, "own-email@example.com");
        em.flush();
        jdbc.update("UPDATE verification_sessions SET email = 'someone-else@example.com' WHERE id = ?::uuid", sessionId);
        em.clear();
        complete(token, sessionId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("NOT_VERIFIED"));
    }

    @Test
    void completeRefusesAnotherAccountsSession() throws Exception {
        released("owner@example.com", UserRole.STUDENT);
        released("intruder@example.com", UserRole.STUDENT);
        String sessionId = verifiedSession(accounts.token("owner@example.com"), "owner@example.com");
        complete(accounts.token("intruder@example.com"), sessionId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("SESSION_INVALID"))
                .andExpect(jsonPath("$.detail.message").value("This verification session belongs to another account"));
        assertThat(users.findByEmail("intruder@example.com").orElseThrow().isVerificationRequired()).isTrue();
    }

    @Test
    void completeWhenNothingIsDue() throws Exception {
        User user = released("nothing-due@example.com", UserRole.STUDENT);
        String token = accounts.token("nothing-due@example.com");
        // Checked before the code: an unverified session still gets ALREADY_VERIFIED.
        String sessionId = sessionId(start(token).andExpect(status().isOk()));
        em.flush();
        jdbc.update("UPDATE users SET email_verified_at = now() WHERE id = ?", user.getId());
        em.clear();
        complete(token, sessionId)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("ALREADY_VERIFIED"))
                .andExpect(jsonPath("$.detail.message").value("Nothing left to verify"));

        // Turning the switch off after start is the same.
        released("switched-off@example.com", UserRole.EVALUATOR);
        String evaluator = accounts.token("switched-off@example.com");
        String evaluatorSession = verifiedSession(evaluator, "switched-off@example.com");
        emailSwitch("evaluator", false);
        complete(evaluator, evaluatorSession)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("ALREADY_VERIFIED"));
    }

    @Test
    void completeRefusesOtherSessions() throws Exception {
        released("other-sessions@example.com", UserRole.STUDENT);
        String token = accounts.token("other-sessions@example.com");
        String signup = steps.start("signup-session@example.com", "student");
        complete(token, signup)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PURPOSE_MISMATCH"));
        complete(token, "00000000-0000-0000-0000-000000000000")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("SESSION_NOT_FOUND"));
        mvc.perform(post("/auth/verification/complete").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void anAccountSessionCantSignUp() throws Exception {
        released("no-signup@example.com", UserRole.STUDENT);
        String sessionId = verifiedSession(accounts.token("no-signup@example.com"), "no-signup@example.com");
        steps.completeStudent(sessionId, "no-signup@example.com", false, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PURPOSE_MISMATCH"));
    }

    @Test
    void needsLogin() throws Exception {
        mvc.perform(post("/auth/verification/start")).andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/verification/complete").contentType(MediaType.APPLICATION_JSON)
                .content("{\"session_id\":\"00000000-0000-0000-0000-000000000000\"}"))
                .andExpect(status().isUnauthorized());
    }
}
