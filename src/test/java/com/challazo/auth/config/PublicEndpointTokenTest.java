package com.challazo.auth.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.security.JwtKeys;
import com.challazo.auth.security.JwtProperties;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * challazo-backend forwards the browser's last access token, even an expired one. Public endpoints
 * ignore it; protected endpoints still answer 401 INVALID_TOKEN.
 */
@IntegrationTest
class PublicEndpointTokenTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JwtKeys keys;

    @Autowired
    JwtProperties props;

    TestAccounts accounts;
    User admin;
    List<String> badTokens;

    @BeforeEach
    void setUp() throws Exception {
        accounts = new TestAccounts(mvc, users, passwordEncoder);
        admin = accounts.create("admin@example.com", UserRole.ADMIN);
        badTokens = List.of(
                TestAccounts.bearer(expiredToken(admin)),
                "Bearer not.a.token",
                "Bearer ");
    }

    /** Signed with the real key, so only the expiry is wrong. */
    String expiredToken(User user) throws Exception {
        Instant issued = Instant.now().minusSeconds(3600);
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(props.issuer())
                .subject(user.getId().toString())
                .issueTime(Date.from(issued))
                .expirationTime(Date.from(issued.plusSeconds(900)))
                .jwtID(UUID.randomUUID().toString())
                .claim("role", "admin")
                .claim("permissions", List.of())
                .claim("profile_completed", true)
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(keys.keyId()).type(JOSEObjectType.JWT).build(),
                claims);
        jwt.sign(new RSASSASigner(keys.privateKey()));
        return jwt.serialize();
    }

    MockHttpServletRequestBuilder json(String path, String body) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void publicPostsIgnoreABadToken() throws Exception {
        for (String token : badTokens) {
            for (String path : List.of("/auth/register/start", "/auth/email/send-otp", "/auth/email/verify-otp",
                    "/auth/register/complete", "/auth/register/evaluator/complete",
                    "/auth/forgot-password/start", "/auth/forgot-password/reset")) {
                // Reaches the controller: the empty body fails validation, not the token check.
                mvc.perform(json(path, "{}").header(HttpHeaders.AUTHORIZATION, token))
                        .andExpect(status().isUnprocessableContent())
                        .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"));
            }

            MvcResult login = mvc.perform(json("/auth/login",
                            "{\"email\":\"admin@example.com\",\"password\":\"%s\"}".formatted(TestAccounts.PASSWORD))
                            .header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isString())
                    .andReturn();
            Cookie refreshCookie = login.getResponse().getCookie("refresh_token");

            mvc.perform(post("/auth/refresh").cookie(refreshCookie).header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isString());
            mvc.perform(post("/auth/logout").header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(jsonPath("$.detail.code").doesNotHaveJsonPath());
        }
    }

    @Test
    void publicGetsIgnoreABadToken() throws Exception {
        for (String token : badTokens) {
            for (String path : List.of("/products", "/universities", "/auth/registration-config",
                    "/.well-known/jwks.json", "/actuator/health")) {
                mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk());
            }
        }
    }

    @Test
    void protectedEndpointsStillRejectABadToken() throws Exception {
        for (String token : badTokens) {
            mvc.perform(get("/auth/me").header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail.code").value("INVALID_TOKEN"))
                    .andExpect(jsonPath("$.detail.message").value("Invalid or expired token"));
            mvc.perform(json("/universities", "{\"name\":\"X\",\"location\":\"Y\"}")
                            .header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail.code").value("INVALID_TOKEN"));
        }
        // A good token still works.
        mvc.perform(get("/auth/me").header(HttpHeaders.AUTHORIZATION, TestAccounts.bearer(accounts.token("admin@example.com"))))
                .andExpect(status().isOk());
    }
}
