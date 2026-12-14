package com.challazo.auth.devui;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

class DevUiTest {

    /** Without the local profile (as in production) nothing serves the dev UI. */
    @Nested
    @IntegrationTest
    class WithoutLocalProfile {

        @Autowired
        private MockMvc mvc;

        @Autowired
        private UserRepository users;

        @Autowired
        private PasswordEncoder passwordEncoder;

        @ParameterizedTest
        @ValueSource(strings = {"/dev-ui", "/dev-ui/", "/dev-ui/index.html", "/dev-ui/app.js", "/dev-ui/style.css"})
        void isNotPublic(String path) throws Exception {
            mvc.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail.code").value("NOT_AUTHENTICATED"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"/dev-ui/", "/dev-ui/index.html", "/dev-ui/app.js"})
        void isNotServedEvenWhenSignedIn(String path) throws Exception {
            TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
            accounts.create("devui.admin@nxtwave.co.in", UserRole.SUPER_ADMIN);
            String token = accounts.token("devui.admin@nxtwave.co.in");
            mvc.perform(get(path).header("Authorization", TestAccounts.bearer(token)))
                    .andExpect(status().isNotFound());
        }
    }

    /** The local profile (mvnw spring-boot:run) serves it at /dev-ui/ without a token. */
    @Nested
    @IntegrationTest
    @ActiveProfiles("local")
    @TestPropertySource(properties = "app.super-admin.email=")
    class WithLocalProfile {

        @Autowired
        private MockMvc mvc;

        @Test
        void servesThePage() throws Exception {
            mvc.perform(get("/dev-ui")).andExpect(redirectedUrl("/dev-ui/"));
            mvc.perform(get("/dev-ui/")).andExpect(status().isOk()).andExpect(forwardedUrl("/dev-ui/index.html"));
            mvc.perform(get("/dev-ui/index.html"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Challazo auth")));
            mvc.perform(get("/dev-ui/app.js")).andExpect(status().isOk());
            mvc.perform(get("/dev-ui/style.css")).andExpect(status().isOk());
        }

        @Test
        void apiStaysProtected() throws Exception {
            mvc.perform(get("/auth/me")).andExpect(status().isUnauthorized());
        }
    }
}
