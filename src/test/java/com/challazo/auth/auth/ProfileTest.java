package com.challazo.auth.auth;

import static com.challazo.auth.TestAccounts.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.TestEmailSender;
import com.challazo.auth.campus.CollegeType;
import com.challazo.auth.product.ProductRepository;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** Student and staff first-login profiles. */
@IntegrationTest
class ProfileTest {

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
    JdbcTemplate jdbc;

    @Autowired
    EntityManager em;

    @Autowired
    TestEmailSender mail;

    TestAccounts accounts;
    SignupSteps steps;

    @BeforeEach
    void setUp() {
        accounts = new TestAccounts(mvc, users, passwordEncoder);
        steps = new SignupSteps(mvc, mail);
    }

    /** A student from the short sign-up on this product, profile not done yet. */
    private String newStudent(String email, String product) throws Exception {
        User user = accounts.create(email, UserRole.STUDENT);
        user.setProduct(products.findByNameIgnoreCase(product).orElseThrow());
        user.setNxtwaveStudent(true);
        user.setProfileCompleted(false);
        users.saveAndFlush(user);
        return accounts.token(email);
    }

    private ResultActions call(String path, String token, String body) throws Exception {
        return mvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String startStudent(String token, String mobile) throws Exception {
        String body = call("/auth/student-profile/start", token, "{\"mobile_number\":\"" + mobile + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.session_id");
    }

    private String completeBody(String sessionId, String mobile, String universityId, String batchId, String niatId) {
        return """
                {"session_id":"%s","mobile_number":"%s","university_id":%s,"batch_id":%s,"niat_id":%s}"""
                .formatted(sessionId, mobile, quote(universityId), quote(batchId), quote(niatId));
    }

    private static String quote(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private UUID university(String name, CollegeType type) {
        return jdbc.queryForObject("INSERT INTO universities (name, location, college_type) VALUES (?, 'Hyderabad', ?) RETURNING id",
                UUID.class, name, type.label());
    }

    private UUID batch(UUID universityId, String name) {
        return jdbc.queryForObject("INSERT INTO batches (university_id, name, total_students) VALUES (?, ?, 60) RETURNING id",
                UUID.class, universityId, name);
    }

    /**
     * /auth/refresh is public, so it works while the profile is not done, even with the
     * incomplete access token sent along. The new token is still marked incomplete.
     */
    @Test
    void refreshWorksWhileTheProfileIsIncomplete() throws Exception {
        newStudent("refresh-student@example.com", "NxtWave Academy");
        User staff = accounts.create("refresh-staff@example.com", UserRole.ADMIN);
        staff.setProfileCompleted(false);
        users.saveAndFlush(staff);

        for (String email : java.util.List.of("refresh-student@example.com", "refresh-staff@example.com")) {
            var login = accounts.loginResult(email, TestAccounts.PASSWORD);
            String oldToken = JsonPath.read(login.getResponse().getContentAsString(), "$.access_token");
            String body = mvc.perform(post("/auth/refresh").cookie(TestAccounts.refreshCookie(login))
                            .header(HttpHeaders.AUTHORIZATION, bearer(oldToken)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.profile_completed").value(false))
                    .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")))
                    .andReturn().getResponse().getContentAsString();
            String newToken = JsonPath.read(body, "$.access_token");
            assertThat(jwtDecoder.decode(newToken).getClaimAsBoolean("profile_completed")).isFalse();
            mvc.perform(get("/auth/me").header(HttpHeaders.AUTHORIZATION, bearer(newToken)))
                    .andExpect(status().isOk());
            mvc.perform(get("/admin/overview").header(HttpHeaders.AUTHORIZATION, bearer(newToken)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.detail.code").value("PROFILE_INCOMPLETE"));
        }
    }

    @Test
    void nonNiatStudentNeedsOnlyMobile() throws Exception {
        String token = newStudent("academy@example.com", "NxtWave Academy");
        call("/auth/student-profile/start", token, "{\"mobile_number\":\"9876543210\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session_id").isNotEmpty())
                .andExpect(jsonPath("$.mobile_number").value("9876543210"))
                .andExpect(jsonPath("$.mobile_verification_required").value(false))
                .andExpect(jsonPath("$.product_category").value("NON_NIAT"));
        String sessionId = startStudent(token, "9876543210");

        String body = call("/auth/student-profile/complete", token, completeBody(sessionId, "9876543210", null, null, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("academy@example.com"))
                .andExpect(jsonPath("$.mobile_no").value("9876543210"))
                .andExpect(jsonPath("$.profile_completed").value(true))
                .andExpect(jsonPath("$.phone_verified").value(false))
                .andExpect(jsonPath("$.product_name").value("NxtWave Academy"))
                .andExpect(jsonPath("$.token_type").value("Bearer"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")))
                .andReturn().getResponse().getContentAsString();
        String newToken = JsonPath.read(body, "$.access_token");
        assertThat(jwtDecoder.decode(newToken).getClaimAsBoolean("profile_completed")).isTrue();

        // The new token opens the rest of the app; the old one is still marked incomplete.
        mvc.perform(get("/products/admin").header(HttpHeaders.AUTHORIZATION, bearer(newToken)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("ADMIN_ACCESS_REQUIRED"));
        mvc.perform(get("/products/admin").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.detail.code").value("PROFILE_INCOMPLETE"));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM verification_sessions WHERE id = ?::uuid",
                Integer.class, sessionId)).isZero();
        // Done once only.
        call("/auth/student-profile/start", newToken, "{\"mobile_number\":\"9876543211\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_ALREADY_COMPLETE"))
                .andExpect(jsonPath("$.detail.message").value("Profile is already complete"));
    }

    @Test
    void niatStudentGivesCampusBatchAndNiatId() throws Exception {
        UUID campus = university("NIAT Hyderabad", CollegeType.NIAT);
        UUID batch = batch(campus, "2026");
        UUID otherCampus = university("NIAT Pune", CollegeType.NIAT);
        UUID otherBatch = batch(otherCampus, "2026");
        UUID nonNiat = university("Other College", CollegeType.NON_NIAT);
        User taken = accounts.create("taken@example.com", UserRole.STUDENT);
        taken.setNiatId("NIAT-1");
        users.saveAndFlush(taken);

        String token = newStudent("niat@example.com", "NIAT");
        String sessionId = startStudent(token, "9876500001");
        String mobile = "9876500001";
        String path = "/auth/student-profile/complete";

        call(path, token, completeBody(sessionId, mobile, null, batch.toString(), "N2"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail.code").value("CAMPUS_REQUIRED"));
        call(path, token, completeBody(sessionId, mobile, campus.toString(), null, "N2"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail.code").value("BATCH_REQUIRED"));
        call(path, token, completeBody(sessionId, mobile, campus.toString(), batch.toString(), " "))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail.code").value("NIAT_ID_REQUIRED"));
        call(path, token, completeBody(sessionId, mobile, UUID.randomUUID().toString(), batch.toString(), "N2"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail.code").value("UNKNOWN_UNIVERSITY"));
        call(path, token, completeBody(sessionId, mobile, nonNiat.toString(), batch.toString(), "N2"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail.code").value("CAMPUS_NOT_NIAT"))
                .andExpect(jsonPath("$.detail.message").value("Select a NIAT campus"));
        call(path, token, completeBody(sessionId, mobile, campus.toString(), UUID.randomUUID().toString(), "N2"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail.code").value("UNKNOWN_BATCH"));
        call(path, token, completeBody(sessionId, mobile, campus.toString(), otherBatch.toString(), "N2"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail.code").value("BATCH_UNIVERSITY_MISMATCH"));
        call(path, token, completeBody(sessionId, mobile, campus.toString(), batch.toString(), "NIAT-1"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail.code").value("NIAT_ID_TAKEN"))
                .andExpect(jsonPath("$.detail.message").value("NIAT ID is already registered"));

        String body = call(path, token, completeBody(sessionId, mobile, campus.toString(), batch.toString(), "NIAT-2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.university").value("NIAT Hyderabad"))
                .andExpect(jsonPath("$.university_id").value(campus.toString()))
                .andExpect(jsonPath("$.university_location").value("Hyderabad"))
                .andExpect(jsonPath("$.batch_id").value(batch.toString()))
                .andExpect(jsonPath("$.batch_name").value("2026"))
                .andExpect(jsonPath("$.college_type").value("NIAT"))
                .andExpect(jsonPath("$.niat_id").value("NIAT-2"))
                .andExpect(jsonPath("$.product_category").value("NIAT"))
                .andReturn().getResponse().getContentAsString();
        Jwt jwt = jwtDecoder.decode(JsonPath.read(body, "$.access_token"));
        assertThat(jwt.getClaimAsString("university_id")).isEqualTo(campus.toString());
        assertThat(jwt.getClaimAsString("batch_id")).isEqualTo(batch.toString());
    }

    @Test
    void inactiveCampusOrBatchCannotBePicked() throws Exception {
        UUID oldCampus = university("NIAT Old", CollegeType.NIAT);
        UUID oldCampusBatch = batch(oldCampus, "2026");
        jdbc.update("UPDATE universities SET is_active = false WHERE id = ?", oldCampus);
        UUID campus = university("NIAT New", CollegeType.NIAT);
        UUID oldBatch = batch(campus, "2025");
        jdbc.update("UPDATE batches SET is_active = false WHERE id = ?", oldBatch);

        String token = newStudent("inactive@example.com", "NIAT");
        String sessionId = startStudent(token, "9876500009");
        String path = "/auth/student-profile/complete";
        call(path, token, completeBody(sessionId, "9876500009", oldCampus.toString(), oldCampusBatch.toString(), "N9"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("UNIVERSITY_INACTIVE"))
                .andExpect(jsonPath("$.detail.message").value("This campus is no longer available. Select another one."));
        call(path, token, completeBody(sessionId, "9876500009", campus.toString(), oldBatch.toString(), "N9"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("BATCH_INACTIVE"));
    }

    @Test
    void studentProfileChecks() throws Exception {
        User other = accounts.create("has-mobile@example.com", UserRole.STUDENT);
        other.setMobileNo("9999900000");
        users.saveAndFlush(other);
        String token = newStudent("checks@example.com", "NxtWave Launchpad");

        call("/auth/student-profile/start", token, "{\"mobile_number\":\"9999900000\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("MOBILE_TAKEN"))
                .andExpect(jsonPath("$.detail.message").value("An account with this mobile number already exists"));
        call("/auth/student-profile/start", token, "{\"mobile_number\":\"123\"}")
                .andExpect(status().isUnprocessableContent());

        String sessionId = startStudent(token, "9876500002");
        call("/auth/student-profile/complete", token, completeBody(sessionId, "9876500003", null, null, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("IDENTIFIER_MISMATCH"))
                .andExpect(jsonPath("$.detail.message").value("Submitted mobile does not match the verified number"));

        String otherToken = newStudent("other@example.com", "NxtWave Launchpad");
        call("/auth/student-profile/complete", otherToken, completeBody(sessionId, "9876500002", null, null, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("SESSION_INVALID"))
                .andExpect(jsonPath("$.detail.message").value("This verification session belongs to another account"));

        String signupSession = steps.start("purpose@example.com", "student");
        call("/auth/student-profile/complete", token, completeBody(signupSession, "9876500002", null, null, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PURPOSE_MISMATCH"));

        // Someone else took the number after start.
        User late = accounts.create("late@example.com", UserRole.STUDENT);
        late.setMobileNo("+919876500002");
        users.saveAndFlush(late);
        call("/auth/student-profile/complete", token, completeBody(sessionId, "9876500002", null, null, null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("MOBILE_TAKEN"));
    }

    @Test
    void onlyStudentsUseTheStudentProfile() throws Exception {
        accounts.create("admin@example.com", UserRole.ADMIN);
        call("/auth/student-profile/start", accounts.token("admin@example.com"), "{\"mobile_number\":\"9876500004\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_NOT_REQUIRED"))
                .andExpect(jsonPath("$.detail.message").value("This account does not need a student profile"));
    }

    // ----- Staff -------------------------------------------------------------

    private String newStaff(String email) throws Exception {
        User user = accounts.create(email, UserRole.ADMIN);
        user.setEmailVerifiedAt(null);
        user.setProfileCompleted(false);
        users.saveAndFlush(user);
        return accounts.token(email);
    }

    private String startStaff(String token, String email, String mobile) throws Exception {
        String body = call("/auth/profile/start", token, """
                {"email":"%s","mobile_number":"%s"}""".formatted(email, mobile))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.session_id");
    }

    private String staffComplete(String sessionId, String email, String mobile, String employeeId) {
        return """
                {"session_id":"%s","email":"%s","mobile_number":"%s","employee_id":"%s"}"""
                .formatted(sessionId, email, mobile, employeeId);
    }

    @Test
    void staffVerifiesEmailThenSavesProfile() throws Exception {
        String token = newStaff("staff@example.com");
        String sessionId = startStaff(token, "Staff@Example.com", "9876511111");

        call("/auth/profile/complete", token, staffComplete(sessionId, "staff@example.com", "9876511111", "EMP1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("NOT_VERIFIED"))
                .andExpect(jsonPath("$.detail.message").value("Email must be verified before this profile can be saved"));

        steps.sendOtp(sessionId, "staff@example.com").andExpect(status().isOk());
        steps.verifyOtp(sessionId, mail.lastCode("staff@example.com")).andExpect(status().isOk());

        call("/auth/profile/complete", token, staffComplete(sessionId, "staff@example.com", "9876522222", "EMP1"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("IDENTIFIER_MISMATCH"));
        User other = accounts.create("emp@example.com", UserRole.ADMIN);
        other.setEmployeeId("EMP1");
        users.saveAndFlush(other);
        call("/auth/profile/complete", token, staffComplete(sessionId, "staff@example.com", "9876511111", "EMP1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("EMPLOYEE_ID_TAKEN"));

        String body = call("/auth/profile/complete", token, staffComplete(sessionId, "staff@example.com", "9876511111", " EMP2 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Profile completed. You can use the screens for your role."))
                .andExpect(jsonPath("$.profile_completed").value(true))
                .andExpect(jsonPath("$.email").value("staff@example.com"))
                .andExpect(jsonPath("$.mobile_no").value("9876511111"))
                .andExpect(jsonPath("$.employee_id").value("EMP2"))
                .andExpect(jsonPath("$.email_verified").value(true))
                .andExpect(jsonPath("$.phone_verified").value(false))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")))
                .andReturn().getResponse().getContentAsString();
        String newToken = JsonPath.read(body, "$.access_token");
        mvc.perform(get("/products/admin").header(HttpHeaders.AUTHORIZATION, bearer(newToken)))
                .andExpect(status().isOk());
    }

    @Test
    void staffProfileChecks() throws Exception {
        User other = accounts.create("phone@example.com", UserRole.STUDENT);
        other.setMobileNo("+919876533333");
        users.saveAndFlush(other);
        String token = newStaff("checks-staff@example.com");

        call("/auth/profile/start", token, "{\"email\":\"someone@example.com\",\"mobile_number\":\"9876544444\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_MISMATCH"))
                .andExpect(jsonPath("$.detail.message").value("Email must be the address this account signs in with"));
        call("/auth/profile/start", token, "{\"email\":\"checks-staff@example.com\",\"mobile_number\":\"9876533333\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("PHONE_TAKEN"));

        String sessionId = startStaff(token, "checks-staff@example.com", "9876544444");
        String otherToken = newStaff("other-staff@example.com");
        call("/auth/profile/complete", otherToken, staffComplete(sessionId, "other-staff@example.com", "9876544444", "E"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("SESSION_INVALID"));

        accounts.create("student@example.com", UserRole.STUDENT);
        call("/auth/profile/start", accounts.token("student@example.com"),
                "{\"email\":\"student@example.com\",\"mobile_number\":\"9876555555\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_NOT_REQUIRED"))
                .andExpect(jsonPath("$.detail.message").value("This account does not need profile setup"));
        accounts.create("done@example.com", UserRole.ADMIN);
        call("/auth/profile/start", accounts.token("done@example.com"),
                "{\"email\":\"done@example.com\",\"mobile_number\":\"9876555555\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_ALREADY_COMPLETE"));
    }

    @Test
    void staffWithoutEmailCheckWhenTurnedOff() throws Exception {
        jdbc.update("UPDATE app_settings SET value = jsonb_set(value, '{application_access,email_verification_enabled}', 'false')"
                + " WHERE key = 'registration'");
        String token = newStaff("quick@example.com");
        String sessionId = startStaff(token, "quick@example.com", "9876566666");
        call("/auth/profile/complete", token, staffComplete(sessionId, "quick@example.com", "9876566666", "Q1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email_verified").value(false));
    }
}
