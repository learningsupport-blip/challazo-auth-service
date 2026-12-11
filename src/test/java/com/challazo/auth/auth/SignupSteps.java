package com.challazo.auth.auth;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.challazo.auth.TestEmailSender;

/** The public sign-up calls, for tests. */
public class SignupSteps {

    public static final String PASSWORD = "Passw0rd!";

    private final MockMvc mvc;
    private final TestEmailSender mail;

    public SignupSteps(MockMvc mvc, TestEmailSender mail) {
        this.mvc = mvc;
        this.mail = mail;
    }

    public ResultActions post(String path, String json) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post(path)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    public String start(String email, String role) throws Exception {
        String body = post("/auth/register/start", """
                {"email":"%s","role":"%s"}""".formatted(email, role))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.session_id");
    }

    public ResultActions sendOtp(String sessionId, String email) throws Exception {
        return post("/auth/email/send-otp", """
                {"session_id":"%s","email":"%s"}""".formatted(sessionId, email));
    }

    public ResultActions verifyOtp(String sessionId, String code) throws Exception {
        return post("/auth/email/verify-otp", """
                {"session_id":"%s","code":"%s"}""".formatted(sessionId, code));
    }

    /** register/start, send-otp and verify-otp. Returns the verified session id. */
    public String verifiedSession(String email, String role) throws Exception {
        String sessionId = start(email, role);
        sendOtp(sessionId, email).andExpect(status().isOk());
        verifyOtp(sessionId, mail.lastCode(email)).andExpect(status().isOk());
        return sessionId;
    }

    public ResultActions completeStudent(String sessionId, String email, boolean nxtwave, String productId)
            throws Exception {
        return post("/auth/register/complete", """
                {"session_id":"%s","first_name":"Asha","last_name":"Rao","email":"%s",
                 "is_nxtwave_student":%s,%s"password":"%s","confirm_password":"%s"}"""
                .formatted(sessionId, email, nxtwave,
                        productId == null ? "" : "\"product_id\":\"" + productId + "\",", PASSWORD, PASSWORD));
    }

    public ResultActions completeEvaluator(String sessionId, String email, String employeeId, String mobile)
            throws Exception {
        return post("/auth/register/evaluator/complete", """
                {"session_id":"%s","first_name":"Ravi","last_name":"Kumar","employee_id":"%s","email":"%s",
                 "mobile_number":"%s","password":"%s","confirm_password":"%s"}"""
                .formatted(sessionId, employeeId, email, mobile, PASSWORD, PASSWORD));
    }
}
