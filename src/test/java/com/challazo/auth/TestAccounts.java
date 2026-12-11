package com.challazo.auth;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** Makes users straight in the database and signs them in, for tests. */
public class TestAccounts {

    public static final String PASSWORD = "Passw0rd!";

    private final MockMvc mvc;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;

    public TestAccounts(MockMvc mvc, UserRepository users, PasswordEncoder passwordEncoder) {
        this.mvc = mvc;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    /** A user with a completed profile and verified email. Students and evaluators are approved. */
    public User create(String email, UserRole role) {
        User user = new User(email, passwordEncoder.encode(PASSWORD), "Test", role.value(), role);
        if (role == UserRole.STUDENT || role == UserRole.EVALUATOR) {
            user.setApprovalStatus(ApprovalStatus.APPROVED);
        }
        user.setEmailVerifiedAt(Instant.now());
        return users.saveAndFlush(user);
    }

    public MvcResult loginResult(String email, String password) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
    }

    /** The access token from a login. */
    public String token(String email) throws Exception {
        return JsonPath.read(loginResult(email, PASSWORD).getResponse().getContentAsString(), "$.access_token");
    }

    public static String bearer(String token) {
        return "Bearer " + token;
    }

    public static Cookie refreshCookie(MvcResult result) {
        return result.getResponse().getCookie("refresh_token");
    }
}
