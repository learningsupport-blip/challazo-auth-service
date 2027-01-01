package com.challazo.auth.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.settings.LegacyHashForTests;
import com.challazo.auth.settings.ProfilePasswordService;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** /internal/settings/profile-password: the Super Admin's second password. */
@IntegrationTest
class InternalProfilePasswordTest {

    static final String SECRET = InternalUserTest.SECRET;
    static final String BASE = "/internal/settings/profile-password";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JsonMapper json;

    @Autowired
    ProfilePasswordService service;

    @Autowired
    UserRepository users;

    ResultActions call(MockHttpServletRequestBuilder request, String secret, String body) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        if (secret != null) {
            request.header(InternalSecretCheck.HEADER, secret);
        }
        return mvc.perform(request);
    }

    ResultActions verify(String password) throws Exception {
        return call(post(BASE + "/verify"), SECRET, json.writeValueAsString(Map.of("password", password)));
    }

    ResultActions change(String current, String next, String changedBy) throws Exception {
        return call(put(BASE), SECRET, json.writeValueAsString(
                Map.of("current_password", current, "new_password", next, "changed_by", changedBy)));
    }

    ResultActions importLegacy(String salt, String hash, int iterations, boolean isDefault) throws Exception {
        return call(post(BASE + "/import"), SECRET, json.writeValueAsString(
                Map.of("salt", salt, "hash", hash, "iterations", iterations, "is_default", isDefault)));
    }

    JsonNode stored() {
        return json.readTree(jdbc.queryForObject(
                "SELECT value::text FROM app_settings WHERE key = 'profile_password'", String.class));
    }

    void removeStored() {
        jdbc.update("DELETE FROM app_settings WHERE key IN ('profile_password', 'profile_password_attempts')");
    }

    void wrongTimes(int times) throws Exception {
        for (int i = 0; i < times; i++) {
            verify("wrong-" + i).andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(false));
        }
    }

    // --- default ---

    @Test
    void startupStoredTheDefault() throws Exception {
        call(get(BASE), SECRET, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.is_default").value(true));
        JsonNode value = stored();
        assertThat(value.get("hash").asString()).startsWith("$2").doesNotContain("12345678");
        assertThat(value.get("is_default").asBoolean()).isTrue();
        assertThat(value.has("legacy")).isFalse();
        verify("12345678").andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void missingShowsNotConfigured() throws Exception {
        removeStored();
        call(get(BASE), SECRET, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(false))
                .andExpect(jsonPath("$.is_default").value(false));
    }

    @Test
    void verifyStoresTheDefaultWhenMissing() throws Exception {
        removeStored();
        verify("12345678").andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(true));
        call(get(BASE), SECRET, null)
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.is_default").value(true));
    }

    @Test
    void ensureDefaultKeepsAnExistingPassword() throws Exception {
        change("12345678", "NewSecret1", "someone").andExpect(status().isOk());
        assertThat(service.ensureDefault()).isFalse();
        verify("NewSecret1").andExpect(jsonPath("$.valid").value(true));
        verify("12345678").andExpect(jsonPath("$.valid").value(false));
    }

    // --- verify ---

    @Test
    void verifyWrongPassword() throws Exception {
        verify("1234567").andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(false));
        verify("").andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(false));
    }

    @Test
    void verifyNeedsAPassword() throws Exception {
        call(post(BASE + "/verify"), SECRET, "{}").andExpect(status().isUnprocessableContent());
    }

    @Test
    void fiveWrongAnswersLock() throws Exception {
        wrongTimes(5);
        verify("12345678")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_PASSWORD_LOCKED"));
        change("12345678", "NewSecret1", "x")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_PASSWORD_LOCKED"));
    }

    @Test
    void fourWrongAnswersDoNotLockAndARightOneResets() throws Exception {
        wrongTimes(4);
        verify("12345678").andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(true));
        wrongTimes(4);
        verify("12345678").andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void lockEndsAfterFifteenMinutes() throws Exception {
        wrongTimes(5);
        verify("12345678").andExpect(status().isTooManyRequests());
        String started = Instant.now().minus(16, ChronoUnit.MINUTES).toString();
        jdbc.update("UPDATE app_settings SET value = jsonb_set(value, '{window_started_at}', to_jsonb(?::text)) "
                + "WHERE key = 'profile_password_attempts'", started);
        verify("12345678").andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(true));
    }

    // --- change ---

    @Test
    void changeWithWrongCurrent() throws Exception {
        change("not-it", "NewSecret1", "x")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_PASSWORD_INCORRECT"));
        verify("12345678").andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void wrongCurrentCountsTowardsTheLock() throws Exception {
        for (int i = 0; i < 5; i++) {
            change("not-it-" + i, "NewSecret1", "x").andExpect(status().isBadRequest());
        }
        verify("12345678").andExpect(status().isTooManyRequests());
    }

    @Test
    void changeWithTooShortNewPassword() throws Exception {
        change("12345678", "12345", "x")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_PASSWORD_INVALID"));
        verify("12345678").andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void changeWithTooLongNewPassword() throws Exception {
        change("12345678", "a".repeat(73), "x")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_PASSWORD_INVALID"));
    }

    @Test
    void changeSucceeds() throws Exception {
        change("12345678", "123456", "backend-uid")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.is_default").value(false));
        verify("123456").andExpect(jsonPath("$.valid").value(true));
        verify("12345678").andExpect(jsonPath("$.valid").value(false));
        call(get(BASE), SECRET, null).andExpect(jsonPath("$.is_default").value(false));
        assertThat(stored().get("hash").asString()).startsWith("$2");
        // "backend-uid" is no account here.
        assertThat(jdbc.queryForObject("SELECT updated_by FROM app_settings WHERE key = 'profile_password'",
                UUID.class)).isNull();
    }

    @Test
    void changeSavesUpdatedByForAUserId() throws Exception {
        UUID admin = users.saveAndFlush(new User("pp.admin@example.com", "x", "Super", "Admin",
                UserRole.SUPER_ADMIN)).getId();
        change("12345678", "NewSecret1", admin.toString()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT updated_by FROM app_settings WHERE key = 'profile_password'",
                UUID.class)).isEqualTo(admin);
    }

    @Test
    void changeWithAnUnknownUuidLeavesUpdatedByEmpty() throws Exception {
        change("12345678", "NewSecret1", UUID.randomUUID().toString()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT updated_by FROM app_settings WHERE key = 'profile_password'",
                UUID.class)).isNull();
    }

    // --- legacy ---

    @Test
    void legacyHashIsCheckedAndSwitchedToBcrypt() throws Exception {
        String salt = "0123456789abcdef0123456789abcdef";
        String hash = LegacyHashForTests.hash("Legacy@99", salt, 1000);
        importLegacy(salt, hash, 1000, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imported").value(true));
        JsonNode value = stored();
        assertThat(value.has("hash")).isFalse();
        assertThat(value.get("legacy").get("hash").asString()).isEqualTo(hash);
        assertThat(value.get("legacy").get("iterations").asInt()).isEqualTo(1000);
        call(get(BASE), SECRET, null)
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.is_default").value(false));

        verify("12345678").andExpect(jsonPath("$.valid").value(false));
        assertThat(stored().has("legacy")).isTrue();

        verify("Legacy@99").andExpect(jsonPath("$.valid").value(true));
        value = stored();
        assertThat(value.has("legacy")).isFalse();
        assertThat(value.get("hash").asString()).startsWith("$2");
        assertThat(value.get("is_default").asBoolean()).isFalse();
        verify("Legacy@99").andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void legacyHashInUpperCaseWorks() throws Exception {
        String salt = "abcdef";
        String hash = LegacyHashForTests.hash("Legacy@99", salt, 10).toUpperCase();
        importLegacy(salt, hash, 10, false).andExpect(status().isOk());
        verify("Legacy@99").andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void changeWithALegacyCurrentPassword() throws Exception {
        String salt = "feedface";
        importLegacy(salt, LegacyHashForTests.hash("Legacy@99", salt, 10), 10, false).andExpect(status().isOk());
        change("Legacy@99", "Newer@123", "x").andExpect(status().isOk());
        assertThat(stored().has("legacy")).isFalse();
        verify("Newer@123").andExpect(jsonPath("$.valid").value(true));
    }

    // --- import ---

    @Test
    void importWhileMissing() throws Exception {
        removeStored();
        String salt = "aa";
        importLegacy(salt, LegacyHashForTests.hash("12345678", salt, 10), 10, true).andExpect(status().isOk());
        call(get(BASE), SECRET, null).andExpect(jsonPath("$.is_default").value(true));
        verify("12345678").andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void importRefusedAfterAChange() throws Exception {
        change("12345678", "NewSecret1", "x").andExpect(status().isOk());
        importLegacy("aa", LegacyHashForTests.hash("x12345", "aa", 10), 10, false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_PASSWORD_ALREADY_SET"));
        verify("NewSecret1").andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void importRefusedAfterAnImportOfAChangedPassword() throws Exception {
        importLegacy("aa", LegacyHashForTests.hash("Legacy@99", "aa", 10), 10, false).andExpect(status().isOk());
        importLegacy("bb", LegacyHashForTests.hash("Other@99", "bb", 10), 10, false)
                .andExpect(status().isConflict());
    }

    @Test
    void importChecksItsBody() throws Exception {
        importLegacy("aa", "not-hex", 10, false).andExpect(status().isUnprocessableContent());
        importLegacy("aa", "abc", 10, false).andExpect(status().isUnprocessableContent());
        importLegacy("aa", "abcd", 0, false).andExpect(status().isUnprocessableContent());
        call(post(BASE + "/import"), SECRET, "{\"salt\":\"aa\",\"hash\":\"abcd\",\"iterations\":10}")
                .andExpect(status().isUnprocessableContent());
    }

    // --- secret ---

    @Test
    void everyEndpointNeedsTheSecret() throws Exception {
        call(get(BASE), null, null).andExpect(status().isUnauthorized());
        call(get(BASE), "wrong", null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
        call(post(BASE + "/verify"), null, "{\"password\":\"12345678\"}").andExpect(status().isUnauthorized());
        call(put(BASE), null, "{\"current_password\":\"12345678\",\"new_password\":\"NewSecret1\"}")
                .andExpect(status().isUnauthorized());
        call(post(BASE + "/import"), null, "{\"salt\":\"aa\",\"hash\":\"abcd\",\"iterations\":10,\"is_default\":false}")
                .andExpect(status().isUnauthorized());
        verify("12345678").andExpect(jsonPath("$.valid").value(true));
    }
}
