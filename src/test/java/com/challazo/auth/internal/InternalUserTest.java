package com.challazo.auth.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.campus.BatchRepository;
import com.challazo.auth.campus.UniversityRepository;
import com.challazo.auth.product.ProductRepository;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** /internal/users with the shared secret (test-internal-secret in tests). */
@IntegrationTest
class InternalUserTest {

    static final String SECRET = "test-internal-secret";

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ProductRepository products;

    @Autowired
    UniversityRepository universities;

    @Autowired
    BatchRepository batches;

    @Test
    void getOneUser() throws Exception {
        User user = new TestAccounts(mvc, users, passwordEncoder).create("one@example.com", UserRole.STUDENT);
        mvc.perform(get("/internal/users/" + user.getId()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId().toString()))
                .andExpect(jsonPath("$.email").value("one@example.com"))
                .andExpect(jsonPath("$.role").value("student"))
                .andExpect(jsonPath("$.is_active").value(true))
                .andExpect(jsonPath("$.user").doesNotExist());
        mvc.perform(get("/internal/users/" + UUID.randomUUID()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("USER_NOT_FOUND"));
    }

    /** Everything challazo-backend needs to build its current user. */
    @Test
    void hasWhatChallazoNeedsForTheCurrentUser() throws Exception {
        UUID campus = jdbc.queryForObject(
                "INSERT INTO universities (name, location) VALUES ('NIAT Hyderabad', 'Hyderabad') RETURNING id", UUID.class);
        UUID batch = jdbc.queryForObject(
                "INSERT INTO batches (university_id, name) VALUES (?, '2026') RETURNING id", UUID.class, campus);
        User user = new TestAccounts(mvc, users, passwordEncoder).create("asha@example.com", UserRole.STUDENT);
        user.setFirstName("Asha");
        user.setLastName("Rao");
        user.setProduct(products.findByNameIgnoreCase("NIAT").orElseThrow());
        user.setUniversity(universities.findById(campus).orElseThrow());
        user.setBatch(batches.findById(batch).orElseThrow());
        user.setNiatId("NIAT-7");
        user.setMobileNo("9876543210");
        users.saveAndFlush(user);

        mvc.perform(get("/internal/users/" + user.getId()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId().toString()))
                .andExpect(jsonPath("$.email").value("asha@example.com"))
                .andExpect(jsonPath("$.first_name").value("Asha"))
                .andExpect(jsonPath("$.last_name").value("Rao"))
                .andExpect(jsonPath("$.name").value("Asha Rao"))
                .andExpect(jsonPath("$.role").value("student"))
                .andExpect(jsonPath("$.product_id").value(user.getProduct().getId().toString()))
                .andExpect(jsonPath("$.product_category").value("NIAT"))
                .andExpect(jsonPath("$.university_id").value(campus.toString()))
                .andExpect(jsonPath("$.batch_id").value(batch.toString()))
                .andExpect(jsonPath("$.niat_id").value("NIAT-7"))
                .andExpect(jsonPath("$.mobile_number").value("9876543210"))
                .andExpect(jsonPath("$.mobile_no").value("9876543210"))
                .andExpect(jsonPath("$.profile_completed").value(true))
                .andExpect(jsonPath("$.approval_status").value("approved"))
                .andExpect(jsonPath("$.is_active").value(true));
    }

    @Test
    void getByEmailHasTheSameBodyAsGetById() throws Exception {
        User user = new TestAccounts(mvc, users, passwordEncoder).create("by.email@example.com", UserRole.ADMIN);
        user.setLegacyUid("fb-by-email");
        user.setMobileNo("9876500401");
        users.saveAndFlush(user);
        String byId = mvc.perform(get("/internal/users/" + user.getId()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // Any case, and spaces around it, find the same user.
        for (String email : List.of("by.email@example.com", "By.Email@EXAMPLE.com", "  BY.EMAIL@example.com ")) {
            mvc.perform(get("/internal/users/by-email").param("email", email).header(InternalSecretCheck.HEADER, SECRET))
                    .andExpect(status().isOk())
                    .andExpect(content().json(byId, JsonCompareMode.STRICT));
        }
    }

    @Test
    void getByEmailFindsARowNotStoredLowerCase() throws Exception {
        User user = new TestAccounts(mvc, users, passwordEncoder).create("mixed@example.com", UserRole.STUDENT);
        jdbc.update("UPDATE users SET email = 'Mixed@Example.COM' WHERE id = ?", user.getId());
        mvc.perform(get("/internal/users/by-email").param("email", "mixed@example.com")
                        .header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId().toString()));
    }

    @Test
    void getByEmailErrors() throws Exception {
        new TestAccounts(mvc, users, passwordEncoder).create("known@example.com", UserRole.STUDENT);
        mvc.perform(get("/internal/users/by-email").param("email", "nobody@example.com")
                        .header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("USER_NOT_FOUND"));
        mvc.perform(get("/internal/users/by-email").param("email", " ").header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"));
        mvc.perform(get("/internal/users/by-email").header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"));
        mvc.perform(get("/internal/users/by-email").param("email", "known@example.com"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
        mvc.perform(get("/internal/users/by-email").param("email", "known@example.com")
                        .header(InternalSecretCheck.HEADER, "wrong"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void needsTheSecret() throws Exception {
        mvc.perform(get("/internal/users/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
        mvc.perform(get("/internal/users/" + UUID.randomUUID()).header(InternalSecretCheck.HEADER, "wrong"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void lookupKeepsOrderAndSkipsUnknown() throws Exception {
        TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
        User a = accounts.create("a@example.com", UserRole.STUDENT);
        User b = accounts.create("b@nxtwave.co.in", UserRole.EVALUATOR);
        mvc.perform(post("/internal/users/lookup").header(InternalSecretCheck.HEADER, SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user_ids\":[\"%s\",\"%s\",\"%s\",\"%s\"]}"
                                .formatted(b.getId(), UUID.randomUUID(), a.getId(), b.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].email").value("b@nxtwave.co.in"))
                .andExpect(jsonPath("$[1].email").value("a@example.com"));
        mvc.perform(post("/internal/users/lookup").header(InternalSecretCheck.HEADER, SECRET)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"user_ids\":[\"nope\"]}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(post("/internal/users/lookup").contentType(MediaType.APPLICATION_JSON).content("{\"user_ids\":[]}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void deleteStudentEitherIdForm() throws Exception {
        TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
        User hex = accounts.create("hex@example.com", UserRole.STUDENT);
        User hyphen = accounts.create("hyphen@example.com", UserRole.STUDENT);
        mvc.perform(delete("/internal/users/" + hex.getId().toString().replace("-", ""))
                        .header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        mvc.perform(delete("/internal/users/" + hyphen.getId()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isNoContent());
        assertThat(users.findById(hex.getId())).isEmpty();
        assertThat(users.findById(hyphen.getId())).isEmpty();

        // Gone now, so a second delete is a 404 with exactly the body challazo-backend checks.
        mvc.perform(delete("/internal/users/" + hex.getId()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isNotFound())
                .andExpect(content().json("{\"detail\":{\"code\":\"USER_NOT_FOUND\",\"message\":\"User not found\"}}",
                        JsonCompareMode.STRICT));
    }

    @Test
    void getAndDeleteByLegacyUid() throws Exception {
        TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
        User migrated = accounts.create("migrated@example.com", UserRole.STUDENT);
        migrated.setLegacyUid("Xq3fZ9kLmN0pQrStUvWxYz123456");
        users.saveAndFlush(migrated);
        User native_ = accounts.create("native@example.com", UserRole.STUDENT);

        mvc.perform(get("/internal/users/Xq3fZ9kLmN0pQrStUvWxYz123456").header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(migrated.getId().toString()))
                .andExpect(jsonPath("$.legacy_uid").value("Xq3fZ9kLmN0pQrStUvWxYz123456"));
        mvc.perform(get("/internal/users/" + migrated.getId().toString().replace("-", ""))
                        .header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.legacy_uid").value("Xq3fZ9kLmN0pQrStUvWxYz123456"));
        mvc.perform(get("/internal/users/" + native_.getId()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.legacy_uid").isEmpty());
        mvc.perform(get("/internal/users/no-such-firebase-uid").header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isNotFound())
                .andExpect(content().json("{\"detail\":{\"code\":\"USER_NOT_FOUND\",\"message\":\"User not found\"}}",
                        JsonCompareMode.STRICT));

        mvc.perform(delete("/internal/users/Xq3fZ9kLmN0pQrStUvWxYz123456").header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isNoContent());
        assertThat(users.findById(migrated.getId())).isEmpty();
        mvc.perform(delete("/internal/users/Xq3fZ9kLmN0pQrStUvWxYz123456").header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("USER_NOT_FOUND"));
        assertThat(users.findById(native_.getId())).isPresent();
    }

    /** Neither a UUID nor a known legacy_uid: 404 USER_NOT_FOUND, never 400. */
    @Test
    void unknownIdIs404NotBadRequest() throws Exception {
        String notFound = "{\"detail\":{\"code\":\"USER_NOT_FOUND\",\"message\":\"User not found\"}}";
        for (String id : List.of("Xk3fA9bQ2mN7pL0sT5vW1yZ4cE8h", "zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz", "not-a-uuid",
                UUID.randomUUID().toString(), UUID.randomUUID().toString().replace("-", ""))) {
            mvc.perform(get("/internal/users/" + id).header(InternalSecretCheck.HEADER, SECRET))
                    .andExpect(status().isNotFound())
                    .andExpect(content().json(notFound, JsonCompareMode.STRICT));
            mvc.perform(delete("/internal/users/" + id).header(InternalSecretCheck.HEADER, SECRET))
                    .andExpect(status().isNotFound())
                    .andExpect(content().json(notFound, JsonCompareMode.STRICT));
        }
    }

    @Test
    void deleteAnyRoleButSuperAdmin() throws Exception {
        TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
        for (UserRole role : List.of(UserRole.EVALUATOR, UserRole.ADMIN)) {
            User user = accounts.create(role.value() + "@nxtwave.co.in", role);
            mvc.perform(delete("/internal/users/" + user.getId()).header(InternalSecretCheck.HEADER, SECRET))
                    .andExpect(status().isNoContent());
            assertThat(users.findById(user.getId())).isEmpty();
        }
        User root = accounts.create("super_admin@nxtwave.co.in", UserRole.SUPER_ADMIN);
        mvc.perform(delete("/internal/users/" + root.getId()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("SUPER_ADMIN_DELETE_LOCKED"))
                .andExpect(jsonPath("$.detail.message").value("A Super Admin account cannot be deleted"));
        assertThat(users.findById(root.getId())).isPresent();
    }

    @Test
    void deleteNeedsTheSecret() throws Exception {
        User user = new TestAccounts(mvc, users, passwordEncoder).create("keep@example.com", UserRole.STUDENT);
        mvc.perform(delete("/internal/users/" + user.getId()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
        mvc.perform(delete("/internal/users/" + user.getId()).header(InternalSecretCheck.HEADER, "wrong"))
                .andExpect(status().isUnauthorized());
        assertThat(users.findById(user.getId())).isPresent();
    }

    @Test
    void disabledWithoutSecret() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new InternalSecretCheck("").check("x"))
                .hasMessage("The internal API is not configured");
    }
}
