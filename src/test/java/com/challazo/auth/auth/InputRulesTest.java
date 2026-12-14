package com.challazo.auth.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.TestEmailSender;
import com.challazo.auth.product.ProductRepository;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** Mobile numbers are exactly 10 digits; new passwords are at least 8 characters. */
@IntegrationTest
class InputRulesTest {

    private static final String MOBILE_ERROR = "mobile_number: Mobile number must be exactly 10 digits";
    private static final String SHORT = "Passw0r";   // 7 characters
    private static final String EIGHT = "Passw0rd";  // 8 characters

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    ProductRepository products;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    TestEmailSender mail;

    TestAccounts accounts;
    SignupSteps steps;

    @BeforeEach
    void setUp() {
        accounts = new TestAccounts(mvc, users, passwordEncoder);
        steps = new SignupSteps(mvc, mail);
    }

    private ResultActions call(String path, String token, String json) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(json);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, TestAccounts.bearer(token));
        }
        return mvc.perform(request);
    }

    private static void expectError(ResultActions result, String message) throws Exception {
        result.andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value(message));
    }

    private String studentWithoutProfile(String email) throws Exception {
        User user = accounts.create(email, UserRole.STUDENT);
        user.setProduct(products.findByNameIgnoreCase("NxtWave Academy").orElseThrow());
        user.setNxtwaveStudent(true);
        user.setProfileCompleted(false);
        users.saveAndFlush(user);
        return accounts.token(email);
    }

    private String staffWithoutProfile(String email) throws Exception {
        User user = accounts.create(email, UserRole.ADMIN);
        user.setProfileCompleted(false);
        users.saveAndFlush(user);
        return accounts.token(email);
    }

    // ----- Mobile number -----------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"+99999975677", "987654321", "98765432101", "98765abcde", "+919876543210", "98765 43210",
            "98765-43210", "", "1234567890123456789012345"})
    void badMobileIsRejectedEverywhere(String mobile) throws Exception {
        // Mobile is optional on register/start: an empty one counts as not sent.
        if (!mobile.isEmpty()) {
            expectError(call("/auth/register/start", null, """
                    {"mobile_number":"%s","email":"m@example.com"}""".formatted(mobile)), MOBILE_ERROR);
        }

        String student = studentWithoutProfile("mobile.student@example.com");
        expectError(call("/auth/student-profile/start", student, """
                {"mobile_number":"%s"}""".formatted(mobile)), MOBILE_ERROR);
        expectError(call("/auth/student-profile/complete", student, """
                {"session_id":"00000000-0000-0000-0000-000000000000","mobile_number":"%s"}""".formatted(mobile)),
                MOBILE_ERROR);

        String staff = staffWithoutProfile("mobile.staff@example.com");
        expectError(call("/auth/profile/start", staff, """
                {"email":"mobile.staff@example.com","mobile_number":"%s"}""".formatted(mobile)), MOBILE_ERROR);
        expectError(call("/auth/profile/complete", staff, """
                {"session_id":"00000000-0000-0000-0000-000000000000","email":"mobile.staff@example.com",
                 "mobile_number":"%s","employee_id":"EMP9"}""".formatted(mobile)), MOBILE_ERROR);

        String sessionId = steps.verifiedSession("mobile.eval@nxtwave.co.in", "evaluator");
        expectError(steps.completeEvaluator(sessionId, "mobile.eval@nxtwave.co.in", "NW77", mobile), MOBILE_ERROR);

        assertThat(users.findAll()).noneMatch(u -> mobile.equals(u.getMobileNo()));
    }

    /** The value from the bug report: a 12-character number used to get "size must be between 8 and 20". */
    @Test
    void plusPrefixedNumberGetsTheTenDigitMessageOnly() throws Exception {
        String token = studentWithoutProfile("plus.prefix@example.com");
        call("/auth/student-profile/start", token, "{\"mobile_number\":\"+99999975677\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("mobile_number: Mobile number must be exactly 10 digits"));
        assertThat(users.findByEmail("plus.prefix@example.com").orElseThrow().getMobileNo()).isNull();
    }

    @Test
    void tenDigitMobileIsSavedAsEntered() throws Exception {
        String token = studentWithoutProfile("ten.digits@example.com");
        String start = call("/auth/student-profile/start", token, "{\"mobile_number\":\"9876543210\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mobile_number").value("9876543210"))
                .andReturn().getResponse().getContentAsString();
        call("/auth/student-profile/complete", token, """
                {"session_id":"%s","mobile_number":"9876543210"}""".formatted(JsonPath.<String>read(start, "$.session_id")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mobile_no").value("9876543210"));
        assertThat(users.findByEmail("ten.digits@example.com").orElseThrow().getMobileNo()).isEqualTo("9876543210");

        String sessionId = steps.verifiedSession("ten.eval@nxtwave.co.in", "evaluator");
        steps.completeEvaluator(sessionId, "ten.eval@nxtwave.co.in", "NW78", "9123456789").andExpect(status().isOk());
        assertThat(users.findByEmail("ten.eval@nxtwave.co.in").orElseThrow().getMobileNo()).isEqualTo("9123456789");
    }

    // ----- Password ----------------------------------------------------------

    private ResultActions studentSignUp(String email, String password) throws Exception {
        String sessionId = steps.verifiedSession(email, "student");
        return steps.post("/auth/register/complete", """
                {"session_id":"%s","first_name":"Asha","last_name":"Rao","email":"%s","is_nxtwave_student":false,
                 "password":"%s","confirm_password":"%s"}""".formatted(sessionId, email, password, password));
    }

    private ResultActions evaluatorSignUp(String email, String employeeId, String mobile, String password)
            throws Exception {
        String sessionId = steps.verifiedSession(email, "evaluator");
        return steps.post("/auth/register/evaluator/complete", """
                {"session_id":"%s","first_name":"Ravi","last_name":"Kumar","employee_id":"%s","email":"%s",
                 "mobile_number":"%s","password":"%s","confirm_password":"%s"}"""
                .formatted(sessionId, employeeId, email, mobile, password, password));
    }

    @Test
    void studentSignUpNeedsEightCharacters() throws Exception {
        expectError(studentSignUp("short.pw@example.com", SHORT), "password: Password must be at least 8 characters");
        studentSignUp("eight.pw@example.com", EIGHT).andExpect(status().isOk());
    }

    @Test
    void evaluatorSignUpNeedsEightCharacters() throws Exception {
        expectError(evaluatorSignUp("short.pw@nxtwave.co.in", "NW81", "9000000081", SHORT),
                "password: Password must be at least 8 characters");
        evaluatorSignUp("eight.pw@nxtwave.co.in", "NW82", "9000000082", EIGHT).andExpect(status().isOk());
    }

    @Test
    void newPasswordNeedsEightCharacters() throws Exception {
        accounts.create("change.pw@example.com", UserRole.STUDENT);
        String token = accounts.token("change.pw@example.com");
        expectError(call("/auth/change-password", token, """
                {"current_password":"%s","new_password":"%s","confirm_new_password":"%s"}"""
                .formatted(TestAccounts.PASSWORD, SHORT, SHORT)), "new_password: Password must be at least 8 characters");
        call("/auth/change-password", token, """
                {"current_password":"%s","new_password":"%s","confirm_new_password":"%s"}"""
                .formatted(TestAccounts.PASSWORD, EIGHT, EIGHT)).andExpect(status().isOk());
    }

    @Test
    void staffUserPasswordNeedsEightCharacters() throws Exception {
        accounts.create("root.pw@example.com", UserRole.SUPER_ADMIN);
        String token = accounts.token("root.pw@example.com");
        String body = """
                {"first_name":"Sam","last_name":"Staff","email":"%s","password":"%s","role_id":"admin"}""";
        expectError(call("/admin/access/users", token, body.formatted("short.staff@example.com", SHORT)),
                "password: Password must be at least 8 characters");
        call("/admin/access/users", token, body.formatted("eight.staff@example.com", EIGHT))
                .andExpect(status().isCreated());
    }

    @Test
    void loginDoesNotCheckTheNewPasswordRule() throws Exception {
        User user = accounts.create("old.pw@example.com", UserRole.STUDENT);
        user.setPasswordHash(passwordEncoder.encode("abc123"));
        users.saveAndFlush(user);
        steps.post("/auth/login", "{\"email\":\"old.pw@example.com\",\"password\":\"abc123\"}")
                .andExpect(status().isOk());
    }
}
