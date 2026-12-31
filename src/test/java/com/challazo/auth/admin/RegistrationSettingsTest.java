package com.challazo.auth.admin;

import static com.challazo.auth.TestAccounts.bearer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** /super-admin/settings/registration. */
@IntegrationTest
class RegistrationSettingsTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestAccounts accounts;
    String root;

    @BeforeEach
    void setUp() throws Exception {
        accounts = new TestAccounts(mvc, users, passwordEncoder);
        accounts.create("root@example.com", UserRole.SUPER_ADMIN);
        root = accounts.token("root@example.com");
    }

    @Test
    void getAndSave() throws Exception {
        mvc.perform(get("/super-admin/settings/registration").header(HttpHeaders.AUTHORIZATION, bearer(root)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.student.mobile_verification_enabled").value(false))
                .andExpect(jsonPath("$.application_access.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.pending_count").value(0))
                .andExpect(jsonPath("$.released_now").value(0));

        mvc.perform(put("/super-admin/settings/registration").header(HttpHeaders.AUTHORIZATION, bearer(root))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"student":{"email_verification_enabled":false,"mobile_verification_enabled":true},
                                 "evaluator":{"email_verification_enabled":false},
                                 "application_access":{"email_verification_enabled":true,"mobile_verification_enabled":false}}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.student.mobile_verification_enabled").value(true))
                .andExpect(jsonPath("$.evaluator.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.evaluator.mobile_verification_enabled").value(true))
                .andExpect(jsonPath("$.mobile_verification_enabled").value(true));

        // The public config shows the stored flags, the student email flag included.
        mvc.perform(get("/auth/registration-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.student.mobile_verification_enabled").value(true))
                .andExpect(jsonPath("$.evaluator.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.application_access.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.email_verification_enabled").value(false))
                .andExpect(jsonPath("$.mobile_verification_enabled").value(true))
                .andExpect(jsonPath("$.student_signup_email_verification_required").value(false));
    }

    @Test
    void publicConfigShowsTheStudentEmailFlagWhenOn() throws Exception {
        mvc.perform(get("/auth/registration-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.email_verification_enabled").value(true))
                .andExpect(jsonPath("$.student_signup_email_verification_required").value(true));
    }

    @Test
    void allThreeBlocksAreRequired() throws Exception {
        mvc.perform(put("/super-admin/settings/registration").header(HttpHeaders.AUTHORIZATION, bearer(root))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"student\":{}}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"));
    }

    @Test
    void onlySuperAdmin() throws Exception {
        accounts.create("admin@example.com", UserRole.ADMIN);
        mvc.perform(get("/super-admin/settings/registration")
                        .header(HttpHeaders.AUTHORIZATION, bearer(accounts.token("admin@example.com"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("SUPER_ADMIN_REQUIRED"));
    }
}
