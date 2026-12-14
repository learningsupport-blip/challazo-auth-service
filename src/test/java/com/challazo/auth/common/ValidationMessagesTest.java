package com.challazo.auth.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** 422 messages name the field in plain words instead of the built-in Java texts. */
@IntegrationTest
class ValidationMessagesTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    private ResultActions postJson(String path, String json) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static void expect(ResultActions result, String message) throws Exception {
        result.andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value(message));
    }

    @Test
    void requiredFields() throws Exception {
        expect(postJson("/auth/email/verify-otp", "{\"session_id\":\"12345678\"}"), "code: Code is required");
        expect(postJson("/auth/login", "{\"password\":\"Passw0rd!\"}"), "email: Email is required");
        expect(postJson("/auth/register/complete", """
                {"session_id":"12345678","first_name":"Asha","last_name":"Rao","email":"a@example.com",
                 "password":"Passw0rd!","confirm_password":"Passw0rd!"}"""),
                "is_nxtwave_student: NxtWave product (yes or no) is required");
    }

    @Test
    void blankAndLength() throws Exception {
        expect(postJson("/auth/register/complete", """
                {"session_id":"12345678","first_name":" ","last_name":"Rao","email":"a@example.com",
                 "is_nxtwave_student":false,"password":"Passw0rd!","confirm_password":"Passw0rd!"}"""),
                "first_name: First name must not be blank");
        expect(postJson("/auth/email/verify-otp", "{\"session_id\":\"short\",\"code\":\"123456\"}"),
                "session_id: Session ID must be at least 8 characters");
    }

    @Test
    void emailFormat() throws Exception {
        expect(postJson("/auth/register/start", "{\"email\":\"not-an-email\"}"),
                "email: Email must be a valid email address");
    }

    @Test
    void queryParameters() throws Exception {
        TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
        accounts.create("messages.admin@example.com", UserRole.SUPER_ADMIN);
        String bearer = TestAccounts.bearer(accounts.token("messages.admin@example.com"));
        expect(mvc.perform(get("/admin/users").param("page", "0").header(HttpHeaders.AUTHORIZATION, bearer)),
                "page: Page must be at least 1");
        expect(mvc.perform(get("/admin/users").param("page", "1").param("page_size", "101")
                .header(HttpHeaders.AUTHORIZATION, bearer)), "page_size: Page size must be at most 100");
    }

    @Test
    void labels() {
        assertThat(FieldMessages.label("first_name")).isEqualTo("First name");
        assertThat(FieldMessages.label("session_id")).isEqualTo("Session ID");
        assertThat(FieldMessages.label("niat_id")).isEqualTo("NIAT ID");
        assertThat(FieldMessages.label("user_ids")).isEqualTo("User IDs");
        assertThat(FieldMessages.label("items[0].name")).isEqualTo("Name");
    }
}
