package com.challazo.auth.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.challazo.auth.IntegrationTest;

/** Settings the Cloud Run deploy relies on: CORS origins, the Swagger switch, the Cloud SQL connector. */
class DeploymentSettingsTest {

    @Nested
    @IntegrationTest
    class Defaults {

        @Autowired
        private MockMvc mvc;

        @Test
        void allowedOriginGetsCorsHeadersWithCredentials() throws Exception {
            mvc.perform(options("/auth/login")
                            .header(HttpHeaders.ORIGIN, "https://challazo.in")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://challazo.in"))
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
            mvc.perform(get("/products").header(HttpHeaders.ORIGIN, "http://localhost:5173"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"));
        }

        @Test
        void otherOriginIsRefused() throws Exception {
            mvc.perform(options("/auth/login")
                            .header(HttpHeaders.ORIGIN, "https://evil.example")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                    .andExpect(status().isForbidden())
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        }

        @Test
        void swaggerIsOnByDefault() throws Exception {
            mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        }

        @Test
        void healthDoesNotDependOnSmtp() throws Exception {
            mvc.perform(get("/actuator/health"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"));
        }

        @Test
        void cloudSqlConnectorIsOnTheClasspath() {
            assertThatCode(() -> Class.forName("com.google.cloud.sql.postgres.SocketFactory"))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    @IntegrationTest
    @TestPropertySource(properties = "SWAGGER_ENABLED=false")
    class SwaggerOff {

        @Autowired
        private MockMvc mvc;

        @Test
        void apiDocsAndUiAreGone() throws Exception {
            mvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
            mvc.perform(get("/swagger-ui.html")).andExpect(status().isNotFound());
        }
    }
}
