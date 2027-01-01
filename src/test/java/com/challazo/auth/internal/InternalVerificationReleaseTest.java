package com.challazo.auth.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * GET /internal/settings/registration, POST /internal/settings/registration/release and
 * POST /internal/users/verification-required.
 */
@IntegrationTest
class InternalVerificationReleaseTest {

    static final String SECRET = InternalUserTest.SECRET;
    static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JdbcTemplate jdbc;

    TestAccounts accounts;

    @BeforeEach
    void setUp() {
        accounts = new TestAccounts(mvc, users, passwordEncoder);
        // Start from no unverified accounts, so the counts are this test's own.
        jdbc.update("UPDATE users SET email_verified_at = now() WHERE email_verified_at IS NULL");
    }

    /** An unverified account created {@code minutes} after T0. */
    User unverified(String email, UserRole role, int minutes) {
        User user;
        if (role == UserRole.CUSTOM) {
            jdbc.update("INSERT INTO roles (id, name, key) VALUES ('release-team', 'Release team', 'release-team')"
                    + " ON CONFLICT (id) DO NOTHING");
            user = new User(email, passwordEncoder.encode(TestAccounts.PASSWORD), "Test", "custom", UserRole.CUSTOM);
            user.setCustomRoleId("release-team");
        } else {
            user = accounts.create(email, role);
        }
        user.setEmailVerifiedAt(null);
        user = users.saveAndFlush(user);
        users.setCreatedAt(user.getId(), T0.plusSeconds(60L * minutes));
        return user;
    }

    ResultActions call(MockHttpServletRequestBuilder request, String secret, String body) throws Exception {
        if (secret != null) {
            request.header(InternalSecretCheck.HEADER, secret);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    ResultActions settingsStatus() throws Exception {
        return call(get("/internal/settings/registration"), SECRET, null);
    }

    ResultActions release(int batchSize) throws Exception {
        return call(post("/internal/settings/registration/release"), SECRET,
                "{\"batch_size\":" + batchSize + ",\"released_by\":\"root@example.com\"}");
    }

    ResultActions switches(boolean student, boolean evaluator, boolean staff) throws Exception {
        return call(put("/internal/settings/registration"), SECRET, """
                {"student":{"email_verification_enabled":%s},"evaluator":{"email_verification_enabled":%s},
                 "application_access":{"email_verification_enabled":%s}}""".formatted(student, evaluator, staff));
    }

    Map<String, Object> row(User user) {
        return jdbc.queryForMap("SELECT verification_required, verification_released_at, verification_released_by"
                + " FROM users WHERE id = ?", user.getId());
    }

    boolean required(User user) {
        return (Boolean) row(user).get("verification_required");
    }

    @Test
    void countsWaitingAndReleased() throws Exception {
        unverified("w1@example.com", UserRole.STUDENT, 1);
        unverified("w2@example.com", UserRole.STUDENT, 2);
        unverified("w3@example.com", UserRole.ADMIN, 3);
        User released = unverified("r1@nxtwave.co.in", UserRole.EVALUATOR, 4);
        released.setVerificationRequired(true);
        users.saveAndFlush(released);
        unverified("root-unverified@example.com", UserRole.SUPER_ADMIN, 5); // never counted
        accounts.create("verified@example.com", UserRole.STUDENT); // verified: not counted

        settingsStatus().andExpect(status().isOk())
                .andExpect(jsonPath("$.student.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.evaluator.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.application_access.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.pending_count").value(3))
                .andExpect(jsonPath("$.released_count").value(1))
                .andExpect(jsonPath("$.released_now").value(0));

        // PUT answers with the counts for the switches it saved.
        switches(false, true, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.student.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.pending_count").value(1))
                .andExpect(jsonPath("$.released_count").value(1))
                .andExpect(jsonPath("$.released_now").value(0));
        switches(false, false, false).andExpect(status().isOk())
                .andExpect(jsonPath("$.pending_count").value(0))
                .andExpect(jsonPath("$.released_count").value(0));
    }

    @Test
    void releasesTheOldestFirst() throws Exception {
        User third = unverified("third@example.com", UserRole.STUDENT, 30);
        User first = unverified("first@example.com", UserRole.CUSTOM, 10);
        User fourth = unverified("fourth@nxtwave.co.in", UserRole.EVALUATOR, 40);
        User second = unverified("second@example.com", UserRole.ADMIN, 20);

        release(2).andExpect(status().isOk())
                .andExpect(jsonPath("$.released_now").value(2))
                .andExpect(jsonPath("$.pending_count").value(2))
                .andExpect(jsonPath("$.released_count").value(2))
                .andExpect(jsonPath("$.student.email_verification_enabled").value(true));
        assertThat(required(first)).isTrue();
        assertThat(required(second)).isTrue();
        assertThat(required(third)).isFalse();
        assertThat(required(fourth)).isFalse();
        Map<String, Object> marked = row(first);
        assertThat(marked.get("verification_released_at")).isNotNull();
        assertThat(marked.get("verification_released_by")).isEqualTo("root@example.com");
        assertThat(row(third).get("verification_released_at")).isNull();

        // A bigger batch than what is left takes the rest; then there is nothing to release.
        release(500).andExpect(status().isOk())
                .andExpect(jsonPath("$.released_now").value(2))
                .andExpect(jsonPath("$.pending_count").value(0))
                .andExpect(jsonPath("$.released_count").value(4));
        assertThat(required(third)).isTrue();
        assertThat(required(fourth)).isTrue();
        release(10).andExpect(status().isOk())
                .andExpect(jsonPath("$.released_now").value(0))
                .andExpect(jsonPath("$.released_count").value(4));
    }

    @Test
    void sameCreatedAtGoesByIdThen() throws Exception {
        List<User> twins = IntStream.range(0, 4)
                .mapToObj(i -> unverified("twin" + i + "@example.com", UserRole.STUDENT, 5))
                .collect(Collectors.toList());
        // PostgreSQL orders uuids byte by byte, the same as their lower-case text.
        twins.sort(Comparator.comparing(user -> user.getId().toString()));

        release(1).andExpect(status().isOk()).andExpect(jsonPath("$.released_now").value(1));
        assertThat(required(twins.get(0))).isTrue();
        for (User twin : twins.subList(1, 4)) {
            assertThat(required(twin)).isFalse();
        }
    }

    @Test
    void releasesOnlyRolesWithTheSwitchOn() throws Exception {
        User student = unverified("student-off@example.com", UserRole.STUDENT, 1);
        User admin = unverified("admin-on@example.com", UserRole.ADMIN, 2);
        User root = unverified("root-on@example.com", UserRole.SUPER_ADMIN, 0);
        switches(false, true, true).andExpect(status().isOk());

        release(500).andExpect(status().isOk())
                .andExpect(jsonPath("$.released_now").value(1))
                .andExpect(jsonPath("$.pending_count").value(0))
                .andExpect(jsonPath("$.released_count").value(1));
        assertThat(required(admin)).isTrue();
        assertThat(required(student)).isFalse();
        assertThat(required(root)).isFalse();
    }

    @Test
    void releaseErrors() throws Exception {
        User waiting = unverified("still-waiting@example.com", UserRole.STUDENT, 1);
        for (int size : new int[] {0, -1, 501}) {
            release(size).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail.code").value("INVALID_BATCH_SIZE"))
                    .andExpect(jsonPath("$.detail.message").value("batch_size must be between 1 and 500"));
        }
        call(post("/internal/settings/registration/release"), SECRET, "{\"released_by\":\"root@example.com\"}")
                .andExpect(status().isUnprocessableContent());
        call(post("/internal/settings/registration/release"), SECRET, "{\"batch_size\":5}")
                .andExpect(status().isUnprocessableContent());

        switches(false, false, false).andExpect(status().isOk());
        release(5).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_VERIFICATION_OFF"))
                .andExpect(jsonPath("$.detail.message").value("Turn email verification on before sending it to users"));
        assertThat(required(waiting)).isFalse();
    }

    @Test
    void copyMarksKnownUnverifiedAccounts() throws Exception {
        User a = unverified("copy-a@example.com", UserRole.STUDENT, 1);
        User b = unverified("copy-b@nxtwave.co.in", UserRole.EVALUATOR, 2);
        User verified = accounts.create("copy-verified@example.com", UserRole.STUDENT);

        call(post("/internal/users/verification-required"), SECRET, """
                {"emails":["Copy-A@Example.com"," copy-b@nxtwave.co.in ","copy-a@example.com",
                           "copy-verified@example.com","Nobody@Example.com"]}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(2))
                .andExpect(jsonPath("$.not_found.length()").value(1))
                .andExpect(jsonPath("$.not_found[0]").value("nobody@example.com"));

        assertThat(required(a)).isTrue();
        assertThat(required(b)).isTrue();
        assertThat(required(verified)).isFalse();
        // Left for challazo-backend, which knows when it released them.
        assertThat(row(a).get("verification_released_at")).isNull();
        settingsStatus().andExpect(jsonPath("$.released_count").value(2)).andExpect(jsonPath("$.pending_count").value(0));

        // Already marked still counts as updated.
        call(post("/internal/users/verification-required"), SECRET, "{\"emails\":[\"copy-a@example.com\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(1))
                .andExpect(jsonPath("$.not_found").isEmpty());
    }

    @Test
    void copyLimits() throws Exception {
        String tooMany = IntStream.range(0, 1001).mapToObj(i -> "\"u" + i + "@example.com\"")
                .collect(Collectors.joining(",", "{\"emails\":[", "]}"));
        call(post("/internal/users/verification-required"), SECRET, tooMany)
                .andExpect(status().isUnprocessableContent());
        String max = IntStream.range(0, 1000).mapToObj(i -> "\"u" + i + "@example.com\"")
                .collect(Collectors.joining(",", "{\"emails\":[", "]}"));
        call(post("/internal/users/verification-required"), SECRET, max)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.not_found.length()").value(1000));
        call(post("/internal/users/verification-required"), SECRET, "{\"emails\":[]}")
                .andExpect(status().isUnprocessableContent());
        call(post("/internal/users/verification-required"), SECRET, "{\"emails\":[\" \"]}")
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void needTheSecret() throws Exception {
        User waiting = unverified("secret-waiting@example.com", UserRole.STUDENT, 1);
        String releaseBody = "{\"batch_size\":5,\"released_by\":\"root@example.com\"}";
        String copyBody = "{\"emails\":[\"secret-waiting@example.com\"]}";
        for (String secret : new String[] {null, "wrong"}) {
            call(get("/internal/settings/registration"), secret, null)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
            call(post("/internal/settings/registration/release"), secret, releaseBody)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
            call(post("/internal/users/verification-required"), secret, copyBody)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
        }
        assertThat(required(waiting)).isFalse();
    }

    @Test
    void aReleasedUserSeesThePopup() throws Exception {
        unverified("popup@example.com", UserRole.STUDENT, 1);
        release(1).andExpect(status().isOk());
        String token = accounts.token("popup@example.com");
        mvc.perform(get("/auth/me").header("Authorization", TestAccounts.bearer(token)))
                .andExpect(jsonPath("$.verification_due.email").value(true));
    }
}
