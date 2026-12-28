package com.challazo.auth.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.challazo.auth.TestAccounts;
import com.challazo.auth.TestcontainersConfiguration;
import com.challazo.auth.otp.VerificationSession;
import com.challazo.auth.otp.VerificationSessionRepository;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * DELETE /internal/users/{id} (any role but Super Admin) with every request committing for real.
 *
 * <p>Not an {@code @IntegrationTest}: there the controller would join the test's read-write
 * transaction, and a delete inside InternalUserController's class-level read-only transaction
 * would not be caught. Its own property gives it its own context and database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "test.isolated-context=internal-user-writes")
class InternalUserDeleteTest {

    static final String SECRET = InternalUserTest.SECRET;

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    VerificationSessionRepository sessions;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void deletedStudentCannotRefreshOrLogIn() throws Exception {
        TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
        User student = accounts.create("gone@example.com", UserRole.STUDENT);
        User other = accounts.create("stays@example.com", UserRole.STUDENT);
        String accessToken = accounts.token("gone@example.com");
        Cookie refresh = TestAccounts.refreshCookie(accounts.loginResult("gone@example.com", TestAccounts.PASSWORD));
        Cookie otherRefresh = TestAccounts.refreshCookie(accounts.loginResult("stays@example.com", TestAccounts.PASSWORD));

        Instant later = Instant.now().plusSeconds(1800);
        UUID profileSession = sessions.save(new VerificationSession(VerificationSession.PURPOSE_STUDENT_PROFILE,
                "student", student.getId(), "gone@example.com", "9876543210", later)).getId();
        // A sign-up session has no user_id; it is found by the email.
        UUID signupSession = sessions.save(new VerificationSession(VerificationSession.PURPOSE_REGISTER,
                "student", null, "gone@example.com", null, later)).getId();
        UUID otherSignup = sessions.save(new VerificationSession(VerificationSession.PURPOSE_REGISTER,
                "student", null, "someone-else@example.com", null, later)).getId();
        assertThat(count("refresh_tokens", student.getId())).isEqualTo(2);

        mvc.perform(delete("/internal/users/" + student.getId().toString().replace("-", ""))
                        .header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isNoContent());

        assertThat(users.findById(student.getId())).isEmpty();
        assertThat(count("refresh_tokens", student.getId())).isZero();
        assertThat(sessions.findById(profileSession)).isEmpty();
        assertThat(sessions.findById(signupSession)).isEmpty();
        assertThat(count("verification_sessions", student.getId())).isZero();

        mvc.perform(post("/auth/refresh").cookie(refresh))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_REFRESH_TOKEN"));
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"gone@example.com\",\"password\":\"%s\"}".formatted(TestAccounts.PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_CREDENTIALS"));
        mvc.perform(post("/auth/email/send-otp").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"session_id\":\"%s\",\"email\":\"gone@example.com\"}".formatted(signupSession)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("SESSION_NOT_FOUND"));
        // The access token still signs, but there is no user behind it any more.
        mvc.perform(get("/auth/me").header(HttpHeaders.AUTHORIZATION, TestAccounts.bearer(accessToken)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/internal/users/" + student.getId()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("USER_NOT_FOUND"));

        // Nobody else is touched.
        assertThat(users.findById(other.getId())).isPresent();
        assertThat(sessions.findById(otherSignup)).isPresent();
        mvc.perform(post("/auth/refresh").cookie(otherRefresh)).andExpect(status().isOk());
    }

    @Test
    void anyRoleButSuperAdminIsDeleted() throws Exception {
        TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
        User evaluator = accounts.create("eval@nxtwave.co.in", UserRole.EVALUATOR);
        User admin = accounts.create("staff-admin@example.com", UserRole.ADMIN);
        User custom = accounts.create("staff-custom@example.com", UserRole.ADMIN);
        custom.setRole(UserRole.CUSTOM);
        custom.setCustomRoleId("admin");
        custom.setLegacyUid("fb-custom-staff");
        users.saveAndFlush(custom);
        User superAdmin = accounts.create("root-delete@example.com", UserRole.SUPER_ADMIN);
        Cookie adminRefresh = TestAccounts.refreshCookie(
                accounts.loginResult("staff-admin@example.com", TestAccounts.PASSWORD));

        for (String id : java.util.List.of(evaluator.getId().toString(), admin.getId().toString(), "fb-custom-staff")) {
            mvc.perform(delete("/internal/users/" + id).header(InternalSecretCheck.HEADER, SECRET))
                    .andExpect(status().isNoContent());
        }
        assertThat(users.findById(evaluator.getId())).isEmpty();
        assertThat(users.findById(admin.getId())).isEmpty();
        assertThat(users.findById(custom.getId())).isEmpty();
        assertThat(count("refresh_tokens", admin.getId())).isZero();
        mvc.perform(post("/auth/refresh").cookie(adminRefresh)).andExpect(status().isUnauthorized());

        mvc.perform(delete("/internal/users/" + superAdmin.getId()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("SUPER_ADMIN_DELETE_LOCKED"));
        assertThat(users.findById(superAdmin.getId())).isPresent();
        mvc.perform(delete("/internal/users/" + UUID.randomUUID()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("USER_NOT_FOUND"));
    }

    private long count(String table, UUID userId) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id = ?", Long.class, userId);
    }
}
