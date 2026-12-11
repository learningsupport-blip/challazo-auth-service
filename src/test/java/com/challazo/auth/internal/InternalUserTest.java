package com.challazo.auth.internal;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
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
    void disabledWithoutSecret() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new InternalSecretCheck("").check("x"))
                .hasMessage("The internal API is not configured");
    }
}
