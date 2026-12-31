package com.challazo.auth.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestEmailSender;
import com.challazo.auth.auth.SignupSteps;
import com.challazo.auth.settings.RegistrationSettingsService;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** PUT /internal/settings/registration: Challazo's registration switches. */
@IntegrationTest
class InternalSettingsTest {

    static final String SECRET = InternalUserTest.SECRET;
    static final String ALL_OFF = """
            {"student":{"email_verification_enabled":false,"mobile_verification_enabled":false},
             "evaluator":{"email_verification_enabled":false,"mobile_verification_enabled":true},
             "application_access":{"email_verification_enabled":false}}""";
    static final String ALL_ON = """
            {"student":{"email_verification_enabled":true},
             "evaluator":{"email_verification_enabled":true},
             "application_access":{"email_verification_enabled":true}}""";

    @Autowired
    MockMvc mvc;

    @Autowired
    TestEmailSender mail;

    @Autowired
    UserRepository users;

    @Autowired
    RegistrationSettingsService settings;

    SignupSteps steps;

    @BeforeEach
    void setUp() {
        steps = new SignupSteps(mvc, mail);
    }

    ResultActions putSettings(String secret, String body) throws Exception {
        MockHttpServletRequestBuilder request = put("/internal/settings/registration")
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (secret != null) {
            request.header(InternalSecretCheck.HEADER, secret);
        }
        return mvc.perform(request);
    }

    @Test
    void savesWithTheSecret() throws Exception {
        putSettings(SECRET, ALL_OFF)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.student.mobile_verification_enabled").value(false))
                .andExpect(jsonPath("$.evaluator.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.evaluator.mobile_verification_enabled").value(true))
                .andExpect(jsonPath("$.application_access.email_verification_enabled").value(false))
                // A flag left out means on, as in the Super Admin endpoint.
                .andExpect(jsonPath("$.application_access.mobile_verification_enabled").value(true))
                .andExpect(jsonPath("$.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.pending_count").value(0));

        assertThat(settings.get().emailRequired(UserRole.STUDENT)).isFalse();
        assertThat(settings.get().emailRequired(UserRole.EVALUATOR)).isFalse();
        assertThat(settings.get().emailRequired(UserRole.ADMIN)).isFalse();
        mvc.perform(get("/auth/registration-config"))
                .andExpect(jsonPath("$.student.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.student_signup_email_verification_required").value(false))
                .andExpect(jsonPath("$.evaluator.email_verification_enabled").value(false));

        putSettings(SECRET, ALL_ON).andExpect(status().isOk());
        assertThat(settings.get().emailRequired(UserRole.STUDENT)).isTrue();
        mvc.perform(get("/auth/registration-config"))
                .andExpect(jsonPath("$.student.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.student_signup_email_verification_required").value(true));
    }

    @Test
    void refusedWithoutTheSecret() throws Exception {
        putSettings(null, ALL_OFF)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
        putSettings("wrong", ALL_OFF)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
        // Nothing was saved.
        assertThat(settings.get().emailRequired(UserRole.STUDENT)).isTrue();
        assertThat(settings.get().emailRequired(UserRole.EVALUATOR)).isTrue();
    }

    @Test
    void allThreeBlocksAreRequired() throws Exception {
        putSettings(SECRET, "{\"student\":{\"email_verification_enabled\":false}}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"));
        assertThat(settings.get().emailRequired(UserRole.STUDENT)).isTrue();
    }

    @Test
    void studentSignUpFollowsTheSwitch() throws Exception {
        putSettings(SECRET, ALL_OFF).andExpect(status().isOk());
        String off = steps.start("switch-off@example.com", "student");
        assertThat(mail.lastCode("switch-off@example.com")).isNull();
        steps.completeStudent(off, "switch-off@example.com", false, null).andExpect(status().isOk());
        assertThat(users.findByEmail("switch-off@example.com").orElseThrow().isEmailVerified()).isFalse();

        putSettings(SECRET, ALL_ON).andExpect(status().isOk());
        String on = steps.start("switch-on@example.com", "student");
        steps.completeStudent(on, "switch-on@example.com", false, null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("NOT_VERIFIED"));
    }
}
