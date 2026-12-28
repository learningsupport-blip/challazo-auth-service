package com.challazo.auth.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.test.web.servlet.ResultActions;

import com.challazo.auth.TestAccounts;
import com.challazo.auth.TestcontainersConfiguration;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * Login and change-password for users migrated from Firebase, with every request committing for
 * real. The test config sets the sample hash parameters from github.com/firebase/scrypt, so the
 * sample account (password "user1password") is used here.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "test.isolated-context=user-migration")
class FirebasePasswordLoginTest {

    static final String SALT = "42xEC+ixf3L2lw==";
    static final String PASSWORD = "user1password";
    static final String HASH =
            "lSrfV15cpx95/sZS2W9c9Kp6i/LVgQNDNC/qzrCnh1SAyZvqmZqAjTdn3aoItz+VHjoZilo78198JAdRuid5lQ==";

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JdbcTemplate jdbc;

    /** A migrated student: Firebase hash and salt, no BCrypt password yet. */
    User migrated(String email) {
        User user = new User(email, null, "Migrated", "Student", UserRole.STUDENT);
        user.setFirebasePassword(HASH, SALT);
        user.setLegacyUid("fb-" + UUID.randomUUID());
        user.setImportedFromFirebase(true);
        return users.saveAndFlush(user);
    }

    ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    Map<String, Object> passwordColumns(UUID id) {
        return jdbc.queryForMap(
                "SELECT password_hash, firebase_password_hash, firebase_salt FROM users WHERE id = ?", id);
    }

    @Test
    void rightFirebasePasswordLogsInAndBecomesBcrypt() throws Exception {
        User user = migrated("fb-login@example.com");

        login("fb-login@example.com", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user_id").value(user.getId().toString()))
                .andExpect(jsonPath("$.access_token").isString());

        Map<String, Object> row = passwordColumns(user.getId());
        assertThat(row.get("firebase_password_hash")).isNull();
        assertThat(row.get("firebase_salt")).isNull();
        String bcrypt = (String) row.get("password_hash");
        assertThat(bcrypt).startsWith("$2");
        assertThat(passwordEncoder.matches(PASSWORD, bcrypt)).isTrue();

        // From now on the BCrypt hash is checked.
        login("fb-login@example.com", PASSWORD).andExpect(status().isOk());
        login("fb-login@example.com", "wrong-password").andExpect(status().isUnauthorized());
    }

    @Test
    void wrongFirebasePasswordChangesNothing() throws Exception {
        User user = migrated("fb-wrong@example.com");
        login("fb-wrong@example.com", "User1password")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_CREDENTIALS"));
        Map<String, Object> row = passwordColumns(user.getId());
        assertThat(row.get("password_hash")).isNull();
        assertThat(row.get("firebase_password_hash")).isEqualTo(HASH);
        assertThat(row.get("firebase_salt")).isEqualTo(SALT);
    }

    @Test
    void changePasswordWithTheFirebasePassword() throws Exception {
        User user = migrated("fb-change@example.com");
        String token = JsonPath.read(login("fb-change@example.com", PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.access_token");
        // The login already moved the password to BCrypt; put the Firebase hash back to test change-password alone.
        jdbc.update("UPDATE users SET password_hash = NULL, firebase_password_hash = ?, firebase_salt = ? WHERE id = ?",
                HASH, SALT, user.getId());

        mvc.perform(post("/auth/change-password").header(HttpHeaders.AUTHORIZATION, TestAccounts.bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"current_password\":\"wrong\",\"new_password\":\"NewPassw0rd!\",\"confirm_new_password\":\"NewPassw0rd!\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("CURRENT_PASSWORD_INCORRECT"));
        assertThat(passwordColumns(user.getId()).get("firebase_password_hash")).isEqualTo(HASH);

        mvc.perform(post("/auth/change-password").header(HttpHeaders.AUTHORIZATION, TestAccounts.bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"current_password\":\"%s\",\"new_password\":\"NewPassw0rd!\",\"confirm_new_password\":\"NewPassw0rd!\"}".formatted(PASSWORD)))
                .andExpect(status().is2xxSuccessful());
        Map<String, Object> row = passwordColumns(user.getId());
        assertThat(row.get("firebase_password_hash")).isNull();
        assertThat(row.get("firebase_salt")).isNull();
        assertThat(passwordEncoder.matches("NewPassw0rd!", (String) row.get("password_hash"))).isTrue();

        login("fb-change@example.com", PASSWORD).andExpect(status().isUnauthorized());
        login("fb-change@example.com", "NewPassw0rd!").andExpect(status().isOk());
    }

    @Test
    void userWithoutPasswordCannotLogIn() throws Exception {
        users.saveAndFlush(new User("fb-nopass@example.com", null, "Phone", "Only", UserRole.STUDENT));
        login("fb-nopass@example.com", "").andExpect(status().is4xxClientError());
        login("fb-nopass@example.com", "anything")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void normalBcryptUsersAreUnchanged() throws Exception {
        new TestAccounts(mvc, users, passwordEncoder).create("bcrypt@example.com", UserRole.STUDENT);
        login("bcrypt@example.com", TestAccounts.PASSWORD).andExpect(status().isOk());
        login("bcrypt@example.com", "Wrong1234").andExpect(status().isUnauthorized());
    }
}
