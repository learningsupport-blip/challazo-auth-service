package com.challazo.auth.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** IDs in URLs: Challazo's 32 hex characters or the hyphenated UUID. */
@IntegrationTest
class UrlIdsTest {

    static final String CAMPUS_HEX = "3f9c0e1b5a4d5b8c2e6f5d4a3b2c1d0e";
    static final String CAMPUS = "3f9c0e1b-5a4d-5b8c-2e6f-5d4a3b2c1d0e";
    static final String BATCH_HEX = "5b1e2a3d7c6f5d0e4a8b7f6c5d4e3f2a";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO universities (id, name, location) VALUES (?, 'NIAT Hyderabad', 'Hyderabad')",
                UUID.fromString(CAMPUS));
        jdbc.update("INSERT INTO batches (id, university_id, name, total_students) VALUES (?, ?, '2026', 60)",
                UUID.fromString("5b1e2a3d-7c6f-5d0e-4a8b-7f6c5d4e3f2a"), UUID.fromString(CAMPUS));
    }

    @Test
    void publicUrlsTakeBothForms() throws Exception {
        mvc.perform(get("/universities/" + CAMPUS_HEX))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(CAMPUS));
        mvc.perform(get("/universities/" + CAMPUS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("NIAT Hyderabad"));
        mvc.perform(get("/universities/" + CAMPUS_HEX.toUpperCase() + "/batches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("2026"));
    }

    @Test
    void adminUrlsTakeBothForms() throws Exception {
        TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
        accounts.create("root@example.com", UserRole.SUPER_ADMIN);
        String token = TestAccounts.bearer(accounts.token("root@example.com"));
        mvc.perform(patch("/universities/" + CAMPUS_HEX + "/batches/" + BATCH_HEX)
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"2026-2030\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("2026-2030"));
        mvc.perform(get("/admin/user/" + "ffffffffffffffffffffffffffffffff").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNotFound());
    }

    @Test
    void otherIdsStillFail() throws Exception {
        mvc.perform(get("/universities/not-an-id")).andExpect(status().isBadRequest());
        mvc.perform(get("/universities/" + CAMPUS_HEX + "0")).andExpect(status().isBadRequest());
    }
}
