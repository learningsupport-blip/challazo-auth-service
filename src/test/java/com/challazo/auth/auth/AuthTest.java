package com.challazo.auth.auth;

import static com.challazo.auth.TestAccounts.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.TestEmailSender;
import com.challazo.auth.product.ProductRepository;
import com.challazo.auth.security.Permissions;
import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** Login, tokens, refresh/logout, change-password, /auth/me and PROFILE_INCOMPLETE. */
@IntegrationTest
class AuthTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    ProductRepository products;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JwtDecoder jwtDecoder;

    @Autowired
    TestEmailSender mail;

    TestAccounts accounts;

    @BeforeEach
    void setUp() {
        accounts = new TestAccounts(mvc, users, passwordEncoder);
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    private ResultActions refresh(Cookie cookie) throws Exception {
        return cookie == null ? mvc.perform(post("/auth/refresh")) : mvc.perform(post("/auth/refresh").cookie(cookie));
    }

    @Test
    void loginReturnsTokenAndRefreshCookie() throws Exception {
        User user = accounts.create("admin@example.com", UserRole.ADMIN);
        MvcResult result = login("Admin@Example.com", TestAccounts.PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user_id").value(user.getId().toString()))
                .andExpect(jsonPath("$.email").value("admin@example.com"))
                .andExpect(jsonPath("$.name").value("Test admin"))
                .andExpect(jsonPath("$.role").value("admin"))
                .andExpect(jsonPath("$.approval_status").doesNotExist())
                .andExpect(jsonPath("$.permissions.length()").value(Permissions.ASSIGNABLE_KEYS.size()))
                .andExpect(jsonPath("$.profile_completed").value(true))
                .andExpect(jsonPath("$.verification_due.mobile").value(false))
                .andExpect(jsonPath("$.message").value("Login successful"))
                .andExpect(jsonPath("$.token_type").value("Bearer"))
                .andExpect(jsonPath("$.expires_in").value(900))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Path=/auth")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Secure")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("SameSite=None")))
                .andReturn();

        String token = JsonPath.read(result.getResponse().getContentAsString(), "$.access_token");
        Jwt jwt = jwtDecoder.decode(token);
        assertThat(jwt.getSubject()).isEqualTo(user.getId().toString());
        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256").containsKey("kid");
        assertThat(jwt.getClaimAsString("role")).isEqualTo("admin");
        assertThat(jwt.getClaimAsStringList("permissions")).containsExactlyElementsOf(Permissions.ASSIGNABLE_KEYS);
        assertThat(jwt.getClaimAsBoolean("profile_completed")).isTrue();
        // Empty claims are left out: staff have no product, campus or batch.
        assertThat(jwt.getClaims()).doesNotContainKeys("product_id", "product_category", "university_id", "batch_id",
                "legacy_uid");
        assertThat(jwt.getExpiresAt()).isBefore(jwt.getIssuedAt().plusSeconds(901));
        assertThat(users.findById(user.getId()).orElseThrow().getLastLoginAt()).isNotNull();
    }

    @Test
    void studentTokenCarriesProduct() throws Exception {
        User student = accounts.create("stud@example.com", UserRole.STUDENT);
        student.setProduct(products.findByNameIgnoreCase("NIAT").orElseThrow());
        users.saveAndFlush(student);
        Jwt jwt = jwtDecoder.decode(accounts.token("stud@example.com"));
        assertThat(jwt.getClaimAsString("product_id")).isEqualTo(student.getProduct().getId().toString());
        assertThat(jwt.getClaimAsString("product_category")).isEqualTo("NIAT");
        assertThat(jwt.getClaimAsStringList("permissions")).isEmpty();
    }

    @Test
    void migratedUserTokenCarriesLegacyUid() throws Exception {
        User student = accounts.create("legacy@example.com", UserRole.STUDENT);
        student.setLegacyUid("Xq3fZ9kLmN0pQrStUvWxYz123456");
        users.saveAndFlush(student);
        Jwt jwt = jwtDecoder.decode(accounts.token("legacy@example.com"));
        assertThat(jwt.getClaimAsString("legacy_uid")).isEqualTo("Xq3fZ9kLmN0pQrStUvWxYz123456");
        assertThat(jwt.getSubject()).isEqualTo(student.getId().toString());
    }

    @Test
    void wrongPasswordOrUnknownEmail() throws Exception {
        accounts.create("someone@example.com", UserRole.STUDENT);
        login("someone@example.com", "Wrong1234")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.detail.message").value("Invalid email or password"));
        login("nobody@example.com", "Wrong1234")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_CREDENTIALS"));
        login("not-an-email", "Wrong1234").andExpect(status().isUnprocessableContent());
    }

    @Test
    void pendingEvaluatorAndDisabledUserCannotLogIn() throws Exception {
        User evaluator = accounts.create("eval@nxtwave.co.in", UserRole.EVALUATOR);
        evaluator.setApprovalStatus(ApprovalStatus.PENDING);
        users.saveAndFlush(evaluator);
        login("eval@nxtwave.co.in", TestAccounts.PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("EVALUATOR_PENDING"))
                .andExpect(jsonPath("$.detail.message").value("Evaluator account pending admin approval"));

        User disabled = accounts.create("off@example.com", UserRole.ADMIN);
        disabled.setActive(false);
        users.saveAndFlush(disabled);
        login("off@example.com", TestAccounts.PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void approvedEvaluatorLogsIn() throws Exception {
        accounts.create("ok@nxtwave.co.in", UserRole.EVALUATOR);
        login("ok@nxtwave.co.in", TestAccounts.PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approval_status").value("approved"));
    }

    @Test
    void meNeedsValidToken() throws Exception {
        mvc.perform(get("/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("NOT_AUTHENTICATED"));
        mvc.perform(get("/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer not.a.token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_TOKEN"));
    }

    @Test
    void meReturnsTheUser() throws Exception {
        User admin = accounts.create("me@example.com", UserRole.ADMIN);
        mvc.perform(get("/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(accounts.token("me@example.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(admin.getId().toString()))
                .andExpect(jsonPath("$.first_name").value("Test"))
                .andExpect(jsonPath("$.name").value("Test admin"))
                .andExpect(jsonPath("$.role").value("admin"))
                .andExpect(jsonPath("$.email_verified").value(true))
                .andExpect(jsonPath("$.phone_verified").value(false))
                .andExpect(jsonPath("$.permissions.length()").value(Permissions.ASSIGNABLE_KEYS.size()))
                .andExpect(jsonPath("$.created_at").value(containsString("+05:30")));
    }

    @Test
    void meForDeletedUserIs404() throws Exception {
        User user = accounts.create("gone@example.com", UserRole.ADMIN);
        String token = accounts.token("gone@example.com");
        users.delete(user);
        users.flush();
        mvc.perform(get("/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("USER_NOT_FOUND"));
    }

    @Test
    void permissionsBecomeAuthorities() throws Exception {
        accounts.create("a@example.com", UserRole.ADMIN);
        accounts.create("s@example.com", UserRole.STUDENT);
        mvc.perform(get("/products/admin").header(HttpHeaders.AUTHORIZATION, bearer(accounts.token("a@example.com"))))
                .andExpect(status().isOk());
        mvc.perform(get("/products/admin").header(HttpHeaders.AUTHORIZATION, bearer(accounts.token("s@example.com"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void refreshRotatesTheToken() throws Exception {
        accounts.create("r@example.com", UserRole.STUDENT);
        Cookie first = TestAccounts.refreshCookie(accounts.loginResult("r@example.com", TestAccounts.PASSWORD));
        MvcResult refreshed = refresh(first)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").isNotEmpty())
                .andExpect(jsonPath("$.role").value("student"))
                .andReturn();
        Cookie second = TestAccounts.refreshCookie(refreshed);
        assertThat(second.getValue()).isNotEqualTo(first.getValue());

        // The old token is spent. Using it again also revokes the new one.
        refresh(first)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_REFRESH_TOKEN"));
        refresh(second).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshNeedsCookie() throws Exception {
        refresh(null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_REFRESH_TOKEN"));
        refresh(new Cookie("refresh_token", "made-up"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshChecksTheAccountAgain() throws Exception {
        User evaluator = accounts.create("later@nxtwave.co.in", UserRole.EVALUATOR);
        Cookie cookie = TestAccounts.refreshCookie(accounts.loginResult("later@nxtwave.co.in", TestAccounts.PASSWORD));
        evaluator.setActive(false);
        users.saveAndFlush(evaluator);
        refresh(cookie)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void logoutRevokesAndClearsCookie() throws Exception {
        accounts.create("bye@example.com", UserRole.STUDENT);
        Cookie cookie = TestAccounts.refreshCookie(accounts.loginResult("bye@example.com", TestAccounts.PASSWORD));
        mvc.perform(post("/auth/logout").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Logged out successfully"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));
        refresh(cookie).andExpect(status().isUnauthorized());
        // Logging out without a cookie is fine too.
        mvc.perform(post("/auth/logout")).andExpect(status().isOk());
    }

    private ResultActions changePassword(String token, String body) throws Exception {
        return mvc.perform(post("/auth/change-password").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void changePassword() throws Exception {
        accounts.create("pw@example.com", UserRole.STUDENT);
        MvcResult login = accounts.loginResult("pw@example.com", TestAccounts.PASSWORD);
        String token = JsonPath.read(login.getResponse().getContentAsString(), "$.access_token");
        Cookie cookie = TestAccounts.refreshCookie(login);

        changePassword(token, "{\"new_password\":\"NewPass12\",\"confirm_new_password\":\"NewPass12\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("CURRENT_PASSWORD_REQUIRED"))
                .andExpect(jsonPath("$.detail.message").value("current_password is required"));
        changePassword(token, """
                {"new_password":"NewPass12","confirm_new_password":"NewPass12","current_password":"Wrong1234"}""")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("CURRENT_PASSWORD_INCORRECT"))
                .andExpect(jsonPath("$.detail.message").value("Current password is incorrect"));
        changePassword(token, """
                {"new_password":"NewPass12","confirm_new_password":"NewPass13","current_password":"Passw0rd!"}""")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(containsString(
                        "New password and confirm new password do not match")));
        changePassword(token, """
                {"new_password":"newpassword","confirm_new_password":"newpassword","current_password":"Passw0rd!"}""")
                .andExpect(status().isUnprocessableContent());
        changePassword(token, """
                {"new_password":"NewPass12","confirm_new_password":"NewPass12","current_password":"Passw0rd!"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password changed successfully. Please log in again."))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));

        refresh(cookie).andExpect(status().isUnauthorized());
        login("pw@example.com", TestAccounts.PASSWORD).andExpect(status().isUnauthorized());
        login("pw@example.com", "NewPass12").andExpect(status().isOk());
    }

    private ResultActions patchMe(String token, String body) throws Exception {
        return mvc.perform(patch("/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void updateOwnProfile() throws Exception {
        accounts.create("stu@example.com", UserRole.STUDENT);
        patchMe(accounts.token("stu@example.com"),
                "{\"first_name\":\" Asha \",\"last_name\":\"Rao\",\"employee_id\":\"E1\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Asha Rao"))
                .andExpect(jsonPath("$.employee_id").doesNotExist());

        User other = accounts.create("other@nxtwave.co.in", UserRole.EVALUATOR);
        other.setEmployeeId("E9");
        users.saveAndFlush(other);
        accounts.create("ev@nxtwave.co.in", UserRole.EVALUATOR);
        String token = accounts.token("ev@nxtwave.co.in");
        patchMe(token, "{\"first_name\":\"Ravi\",\"last_name\":\"K\",\"employee_id\":\"E9\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("EMPLOYEE_ID_TAKEN"));
        patchMe(token, "{\"first_name\":\"Ravi\",\"last_name\":\"K\",\"employee_id\":\"  \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("EMPLOYEE_ID_REQUIRED"))
                .andExpect(jsonPath("$.detail.message").value("Employee ID is required"));
        patchMe(token, "{\"first_name\":\"Ravi\",\"last_name\":\"K\",\"employee_id\":\"E10\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employee_id").value("E10"));
        patchMe(token, "{\"first_name\":\"\",\"last_name\":\"K\"}")
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void signupSignsTheStudentInWithIncompleteProfile() throws Exception {
        SignupSteps steps = new SignupSteps(mvc, mail);
        String sessionId = steps.verifiedSession("new@example.com", "student");
        MvcResult result = steps.completeStudent(sessionId, "new@example.com", false, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").isNotEmpty())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")))
                .andReturn();
        String token = JsonPath.read(result.getResponse().getContentAsString(), "$.access_token");
        assertThat(jwtDecoder.decode(token).getClaimAsBoolean("profile_completed")).isFalse();

        mvc.perform(get("/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile_completed").value(false))
                .andExpect(jsonPath("$.product_category").value("GENERAL"));
        changePassword(token, """
                {"new_password":"NewPass12","confirm_new_password":"NewPass12","current_password":"Passw0rd!"}""")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_INCOMPLETE"))
                .andExpect(jsonPath("$.detail.message").value(
                        "Complete your profile (portal linked mobile number and details) to continue."));
        // Public endpoints still work with the token.
        mvc.perform(get("/products").header(HttpHeaders.AUTHORIZATION, bearer(token))).andExpect(status().isOk());
    }

    @Test
    void staffWithIncompleteProfileIsBlocked() throws Exception {
        User admin = accounts.create("new-admin@example.com", UserRole.ADMIN);
        admin.setProfileCompleted(false);
        users.saveAndFlush(admin);
        mvc.perform(get("/products/admin").header(HttpHeaders.AUTHORIZATION, bearer(accounts.token("new-admin@example.com"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_INCOMPLETE"))
                .andExpect(jsonPath("$.detail.message").value(
                        "Verify your email and mobile number and add your employee ID before continuing."));
    }

    @Test
    void jwksIsPublic() throws Exception {
        String token = accounts.token(accounts.create("k@example.com", UserRole.STUDENT).getEmail());
        String kid = (String) jwtDecoder.decode(token).getHeaders().get("kid");
        mvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].alg").value("RS256"))
                .andExpect(jsonPath("$.keys[0].use").value("sig"))
                .andExpect(jsonPath("$.keys[0].kid").value(kid))
                .andExpect(jsonPath("$.keys[0].n").isNotEmpty())
                .andExpect(jsonPath("$.keys[0].d").doesNotExist());
    }
}
