package com.challazo.auth.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestEmailSender;

/**
 * The user's product, campus and batch are lazy. Other tests run inside one test transaction,
 * which keeps the persistence context open and hides a lazy read after the service's
 * transaction ends (500 in the running app). These run without it, like real requests.
 */
@IntegrationTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class LazyUserFieldsTest {

    private static final String EMAIL = "lazy.student@example.com";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestEmailSender mail;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM refresh_tokens WHERE user_id IN (SELECT id FROM users WHERE email = ?)", EMAIL);
        jdbc.update("DELETE FROM verification_sessions WHERE email = ?"
                + " OR user_id IN (SELECT id FROM users WHERE email = ?)", EMAIL, EMAIL);
        jdbc.update("DELETE FROM otp_send_log WHERE email = ?", EMAIL);
        jdbc.update("DELETE FROM users WHERE email = ?", EMAIL);
    }

    @Test
    void signedUpStudentWithProductCanReadAndEditProfile() throws Exception {
        SignupSteps steps = new SignupSteps(mvc, mail);
        String productId = jdbc.queryForObject("SELECT id::text FROM products WHERE name = 'NxtWave Academy'",
                String.class);
        String sessionId = steps.verifiedSession(EMAIL, "student");
        steps.completeStudent(sessionId, EMAIL, true, productId).andExpect(status().isOk());

        String login = steps.post("/auth/login", """
                {"email":"%s","password":"%s"}""".formatted(EMAIL, SignupSteps.PASSWORD))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(login, "$.access_token");
        String userId = JsonPath.read(login, "$.user_id");

        mvc.perform(get("/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.product_id").value(productId))
                .andExpect(jsonPath("$.product_name").value("NxtWave Academy"))
                .andExpect(jsonPath("$.profile_completed").value(false));

        mvc.perform(patch("/auth/me").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"first_name":"Asha","last_name":"R"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Asha R"))
                .andExpect(jsonPath("$.product_name").value("NxtWave Academy"));

        String start = mvc.perform(post("/auth/student-profile/start").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"mobile_number":"9876501234"}"""))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String complete = mvc.perform(post("/auth/student-profile/complete")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"session_id":"%s","mobile_number":"9876501234"}"""
                        .formatted(JsonPath.<String>read(start, "$.session_id"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.product_name").value("NxtWave Academy"))
                .andReturn().getResponse().getContentAsString();
        String newToken = JsonPath.read(complete, "$.access_token");

        mvc.perform(get("/auth/me").header("Authorization", "Bearer " + newToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.product_name").value("NxtWave Academy"))
                .andExpect(jsonPath("$.profile_completed").value(true));

        mvc.perform(get("/internal/users/" + userId).header("X-Internal-Secret", "test-internal-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.product_name").value("NxtWave Academy"));
    }
}
