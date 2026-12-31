package com.challazo.auth.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestEmailSender;
import com.challazo.auth.product.ProductCategory;
import com.challazo.auth.product.ProductRepository;
import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** register/complete (student, V2 form) and register/evaluator/complete. */
@IntegrationTest
class RegistrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    TestEmailSender mail;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManager em;

    @Autowired
    UserRepository users;

    @Autowired
    ProductRepository products;

    @Autowired
    PasswordEncoder passwordEncoder;

    SignupSteps steps;

    @BeforeEach
    void setUp() {
        steps = new SignupSteps(mvc, mail);
    }

    private String productId(String name) {
        return products.findByNameIgnoreCase(name).orElseThrow().getId().toString();
    }

    @Test
    void nxtwaveStudentSignsUpOnTheirProduct() throws Exception {
        String sessionId = steps.verifiedSession("asha@example.com", "student");
        steps.completeStudent(sessionId, "asha@example.com", true, productId("NxtWave Academy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user_id").isNotEmpty())
                .andExpect(jsonPath("$.email").value("asha@example.com"))
                .andExpect(jsonPath("$.name").value("Asha Rao"))
                .andExpect(jsonPath("$.role").value("student"))
                .andExpect(jsonPath("$.approval_status").value("approved"))
                .andExpect(jsonPath("$.profile_completed").value(false))
                .andExpect(jsonPath("$.verification_due.email").value(false))
                .andExpect(jsonPath("$.message").value("Registration successful"));

        User user = users.findByEmail("asha@example.com").orElseThrow();
        assertThat(user.getRole()).isEqualTo(UserRole.STUDENT);
        assertThat(user.getApprovalStatus()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(user.isProfileCompleted()).isFalse();
        assertThat(user.isEmailVerified()).isTrue();
        assertThat(user.getNxtwaveStudent()).isTrue();
        assertThat(user.getProduct().getName()).isEqualTo("NxtWave Academy");
        assertThat(passwordEncoder.matches(SignupSteps.PASSWORD, user.getPasswordHash())).isTrue();
        assertThat(user.getPasswordHash()).startsWith("$2");
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM verification_sessions WHERE id = ?::uuid",
                Integer.class, sessionId)).isZero();
    }

    @Test
    void otherStudentsGoOnGeneral() throws Exception {
        String sessionId = steps.verifiedSession("general@example.com", "student");
        steps.completeStudent(sessionId, "general@example.com", false, null).andExpect(status().isOk());
        User user = users.findByEmail("general@example.com").orElseThrow();
        assertThat(user.getProduct().getCategory()).isEqualTo(ProductCategory.GENERAL);
        assertThat(user.getNxtwaveStudent()).isFalse();
    }

    @Test
    void emailMustBeVerifiedAndMatch() throws Exception {
        String sessionId = steps.start("unverified@example.com", "student");
        steps.completeStudent(sessionId, "unverified@example.com", false, null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("NOT_VERIFIED"))
                .andExpect(jsonPath("$.detail.message").value("Verify your email with the OTP before signing up"));

        String verified = steps.verifiedSession("verified@example.com", "student");
        steps.completeStudent(verified, "someone@example.com", false, null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_MISMATCH"))
                .andExpect(jsonPath("$.detail.message").value("Email does not match the verified email"));
    }

    @Test
    void emailTakenAfterVerification() throws Exception {
        String sessionId = steps.verifiedSession("race@example.com", "student");
        jdbc.update("INSERT INTO users (email, password_hash, first_name, role) VALUES ('race@example.com', 'x', 'R', 'student')");
        steps.completeStudent(sessionId, "race@example.com", false, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_TAKEN"));
    }

    @Test
    void evaluatorSessionCannotCreateStudent() throws Exception {
        String sessionId = steps.verifiedSession("eval@nxtwave.co.in", "evaluator");
        steps.completeStudent(sessionId, "eval@nxtwave.co.in", false, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("ROLE_MISMATCH"))
                .andExpect(jsonPath("$.detail.message").value(
                        "This verification session is for evaluator registration, not student"));
    }

    @Test
    void productRules() throws Exception {
        String sessionId = steps.verifiedSession("product@example.com", "student");
        steps.completeStudent(sessionId, "product@example.com", true, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PRODUCT_ID_REQUIRED"))
                .andExpect(jsonPath("$.detail.message").value("Select your product"));
        steps.completeStudent(sessionId, "product@example.com", true, UUID.randomUUID().toString())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("PRODUCT_NOT_FOUND"));
        steps.completeStudent(sessionId, "product@example.com", true, productId("General"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PRODUCT_NOT_SELECTABLE"));
        em.flush();
        jdbc.update("UPDATE products SET is_active = false WHERE name = 'NIAT'");
        em.clear();
        steps.completeStudent(sessionId, "product@example.com", true, productId("NIAT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PRODUCT_INACTIVE"))
                .andExpect(jsonPath("$.detail.message").value("This product is not available for sign-up"));
    }

    @Test
    void generalProductMissing() throws Exception {
        String sessionId = steps.verifiedSession("nogeneral@example.com", "student");
        em.flush();
        jdbc.update("DELETE FROM products WHERE category = 'GENERAL'");
        em.clear();
        steps.completeStudent(sessionId, "nogeneral@example.com", false, null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("GENERAL_PRODUCT_MISSING"));
    }

    @Test
    void bodyValidation() throws Exception {
        String sessionId = steps.verifiedSession("body@example.com", "student");
        steps.post("/auth/register/complete", """
                {"session_id":"%s","first_name":"A","last_name":"R","email":"body@example.com",
                 "is_nxtwave_student":false,"password":"Passw0rd!","confirm_password":"Passw0rd?"}"""
                .formatted(sessionId))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(org.hamcrest.Matchers.containsString(
                        "Password and confirm password do not match")));
        steps.post("/auth/register/complete", """
                {"session_id":"%s","first_name":"A","last_name":"R","email":"body@example.com",
                 "is_nxtwave_student":false,"password":"password","confirm_password":"password"}"""
                .formatted(sessionId))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(
                        "password: Password must contain at least 1 letter and 1 number"));
        steps.post("/auth/register/complete", """
                {"session_id":"%s","first_name":"A","last_name":"R","email":"body@example.com",
                 "is_nxtwave_student":false,"password":"Pass1","confirm_password":"Pass1"}"""
                .formatted(sessionId))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("password: Password must be at least 8 characters"));
        steps.post("/auth/register/complete", """
                {"session_id":"%s","first_name":"A","last_name":"R","email":"body@example.com",
                 "is_nxtwave_student":false,"password":"Passw0rd!","confirm_password":"Passw0rd!",
                 "mobile_number":"9876543210","niat_id":"N1"}""".formatted(sessionId))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("These fields are not part of the short sign-up "
                        + "form; send them on profile completion instead: niat_id, mobile_number"));
        steps.post("/auth/register/complete", """
                {"session_id":"%s","first_name":"A","last_name":"R","email":"body@example.com",
                 "password":"Passw0rd!","confirm_password":"Passw0rd!"}""".formatted(sessionId))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(org.hamcrest.Matchers.containsString(
                        "is_nxtwave_student")));
    }

    @Test
    void evaluatorSignsUpPending() throws Exception {
        String sessionId = steps.verifiedSession("ravi@nxtwave.co.in", "evaluator");
        steps.completeEvaluator(sessionId, "ravi@nxtwave.co.in", "NW100", "9876543210")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("evaluator"))
                .andExpect(jsonPath("$.approval_status").value("pending"))
                .andExpect(jsonPath("$.access_token").doesNotExist())
                .andExpect(jsonPath("$.message").value(
                        "Evaluator registration submitted. Your account is pending admin approval."));
        User user = users.findByEmail("ravi@nxtwave.co.in").orElseThrow();
        assertThat(user.getApprovalStatus()).isEqualTo(ApprovalStatus.PENDING);
        assertThat(user.getEmployeeId()).isEqualTo("NW100");
        assertThat(user.getMobileNo()).isEqualTo("9876543210");
        assertThat(user.isEmailVerified()).isTrue();
        assertThat(user.isPhoneVerified()).isFalse();
    }

    @Test
    void evaluatorChecks() throws Exception {
        String unverified = steps.start("e1@nxtwave.co.in", "evaluator");
        steps.completeEvaluator(unverified, "e1@nxtwave.co.in", "NW1", "9876543210")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("NOT_VERIFIED"))
                .andExpect(jsonPath("$.detail.message").value("Email must be verified before registration"));

        String verified = steps.verifiedSession("e2@nxtwave.co.in", "evaluator");
        steps.completeEvaluator(verified, "e3@nxtwave.co.in", "NW2", "9876543210")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("IDENTIFIER_MISMATCH"));
        steps.completeEvaluator(verified, "e2@gmail.com", "NW2", "9876543210")
                .andExpect(status().isUnprocessableContent());

        jdbc.update("INSERT INTO users (email, password_hash, first_name, role, approval_status, employee_id, mobile_no)"
                + " VALUES ('old@nxtwave.co.in', 'x', 'O', 'evaluator', 'pending', 'NW2', '+919999999999')");
        steps.completeEvaluator(verified, "e2@nxtwave.co.in", "NW2", "9876543210")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("EMPLOYEE_ID_TAKEN"))
                .andExpect(jsonPath("$.detail.message").value("Employee ID is already registered"));
        steps.completeEvaluator(verified, "e2@nxtwave.co.in", "NW3", "9999999999")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("PHONE_TAKEN"));

        String student = steps.verifiedSession("s@example.com", "student");
        steps.completeEvaluator(student, "s@nxtwave.co.in", "NW4", "9876543211")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("ROLE_MISMATCH"));
    }

    /** Sets one stored email switch: role is "student" or "evaluator". */
    private void emailSwitch(String role, boolean on) {
        jdbc.update("UPDATE app_settings SET value = jsonb_set(value, ?::text[], ?::jsonb) WHERE key = 'registration'",
                "{" + role + ",email_verification_enabled}", String.valueOf(on));
    }

    @Test
    void evaluatorWithoutEmailCheckWhenTurnedOff() throws Exception {
        emailSwitch("evaluator", false);
        String sessionId = steps.start("off@nxtwave.co.in", "evaluator");
        assertThat(mail.lastCode("off@nxtwave.co.in")).isNull();
        steps.completeEvaluator(sessionId, "off@nxtwave.co.in", "NW9", "9876500000").andExpect(status().isOk());
        assertThat(users.findByEmail("off@nxtwave.co.in").orElseThrow().isEmailVerified()).isFalse();
    }

    @Test
    void evaluatorNeedsTheEmailCodeWhenTurnedOn() throws Exception {
        emailSwitch("evaluator", true);
        String unverified = steps.start("on-eval@nxtwave.co.in", "evaluator");
        steps.completeEvaluator(unverified, "on-eval@nxtwave.co.in", "NW20", "9876500020")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("NOT_VERIFIED"));

        String verified = steps.verifiedSession("on-eval2@nxtwave.co.in", "evaluator");
        steps.completeEvaluator(verified, "on-eval2@nxtwave.co.in", "NW21", "9876500021").andExpect(status().isOk());
        assertThat(users.findByEmail("on-eval2@nxtwave.co.in").orElseThrow().isEmailVerified()).isTrue();
    }

    @Test
    void studentWithoutEmailCheckWhenTurnedOff() throws Exception {
        emailSwitch("student", false);
        // register/start works and sends no code.
        String sessionId = steps.start("off-student@example.com", "student");
        assertThat(mail.lastCode("off-student@example.com")).isNull();

        steps.completeStudent(sessionId, "off-student@example.com", false, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("student"))
                .andExpect(jsonPath("$.access_token").isNotEmpty());
        User user = users.findByEmail("off-student@example.com").orElseThrow();
        assertThat(user.isEmailVerified()).isFalse();
        assertThat(user.getEmailVerifiedAt()).isNull();
        assertThat(user.getApprovalStatus()).isEqualTo(ApprovalStatus.APPROVED);
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM verification_sessions WHERE id = ?::uuid",
                Integer.class, sessionId)).isZero();
    }

    @Test
    void studentWithSwitchOffStillFollowsTheOtherRules() throws Exception {
        emailSwitch("student", false);
        String student = steps.start("off-taken@example.com", "student");
        jdbc.update("INSERT INTO users (email, password_hash, first_name, role) VALUES ('off-taken@example.com', 'x', 'T', 'student')");
        steps.completeStudent(student, "off-taken@example.com", false, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_TAKEN"));

        String evaluator = steps.start("off-role@nxtwave.co.in", "evaluator");
        steps.completeStudent(evaluator, "off-role@nxtwave.co.in", false, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("ROLE_MISMATCH"));
    }

    @Test
    void studentNeedsTheEmailCodeWhenTurnedOn() throws Exception {
        emailSwitch("student", true);
        String unverified = steps.start("on-student@example.com", "student");
        steps.completeStudent(unverified, "on-student@example.com", false, null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("NOT_VERIFIED"));

        steps.sendOtp(unverified, "on-student@example.com").andExpect(status().isOk());
        steps.verifyOtp(unverified, mail.lastCode("on-student@example.com")).andExpect(status().isOk());
        steps.completeStudent(unverified, "on-student@example.com", false, null).andExpect(status().isOk());
        User user = users.findByEmail("on-student@example.com").orElseThrow();
        assertThat(user.isEmailVerified()).isTrue();
        assertThat(user.getEmailVerifiedAt()).isNotNull();
    }
}
