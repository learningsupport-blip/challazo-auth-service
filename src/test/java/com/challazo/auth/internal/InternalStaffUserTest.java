package com.challazo.auth.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.challazo.auth.TestAccounts;
import com.challazo.auth.TestcontainersConfiguration;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * POST, PATCH and PUT password on /internal/users: staff and evaluators edited in challazo-backend.
 * Every request commits for real (the controller's class-level transaction is read-only, so a
 * write that lands in it would be lost and this test would see it). Each test uses its own emails.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "test.isolated-context=internal-user-writes")
class InternalStaffUserTest {

    static final String SECRET = InternalUserTest.SECRET;
    static final String NEW_PASSWORD = "NewPassw0rd!";

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JdbcTemplate jdbc;

    ResultActions call(MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header(InternalSecretCheck.HEADER, SECRET);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    ResultActions create(String body) throws Exception {
        return call(post("/internal/users"), body);
    }

    ResultActions update(String id, String body) throws Exception {
        return call(patch("/internal/users/" + id), body);
    }

    /** A custom role with the overview and student_management permissions. */
    void role(String id) throws Exception {
        call(put("/internal/roles/" + id), "{\"name\":\"" + id + "\",\"permissions\":[\"overview\",\"student_management\"]}")
                .andExpect(status().isCreated());
    }

    ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    static JWTClaimsSet claims(MvcResult login) throws Exception {
        String token = JsonPath.read(login.getResponse().getContentAsString(), "$.access_token");
        return SignedJWT.parse(token).getJWTClaimsSet();
    }

    @Test
    void createCustomRoleStaffWithoutPassword() throws Exception {
        role("campus-team-a");
        create("""
                {"legacy_uid":"fb-staff-a","email":"Staff.A@Example.com","first_name":"Staff","last_name":"A",
                 "role":"custom","custom_role_id":"campus-team-a"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("staff.a@example.com"))
                .andExpect(jsonPath("$.role").value("custom"))
                .andExpect(jsonPath("$.custom_role_id").value("campus-team-a"))
                .andExpect(jsonPath("$.custom_role_name").value("campus-team-a"))
                .andExpect(jsonPath("$.permissions.length()").value(2))
                .andExpect(jsonPath("$.legacy_uid").value("fb-staff-a"))
                .andExpect(jsonPath("$.profile_completed").value(false))
                .andExpect(jsonPath("$.approval_status").doesNotExist())
                .andExpect(jsonPath("$.email_verified").value(false))
                .andExpect(jsonPath("$.is_active").value(true));

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT password_hash, imported_from_firebase FROM users WHERE legacy_uid = 'fb-staff-a'");
        assertThat(row.get("password_hash")).isNull();
        assertThat(row.get("imported_from_firebase")).isEqualTo(false);
        login("staff.a@example.com", NEW_PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_CREDENTIALS"));
        call(get("/internal/users/fb-staff-a"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.custom_role_id").value("campus-team-a"));
    }

    @Test
    void createWithPasswordLogsInWithStaffClaims() throws Exception {
        role("campus-team-b");
        create("""
                {"legacy_uid":"fb-staff-b","email":"staff-b@example.com","first_name":"Staff",
                 "custom_role_id":"campus-team-b","password":"%s"}""".formatted(NEW_PASSWORD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("custom"));

        MvcResult login = login("staff-b@example.com", NEW_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("custom"))
                .andExpect(jsonPath("$.custom_role_id").value("campus-team-b"))
                .andExpect(jsonPath("$.profile_completed").value(false))
                .andReturn();
        JWTClaimsSet claims = claims(login);
        assertThat(claims.getStringClaim("role")).isEqualTo("custom");
        assertThat(claims.getStringListClaim("permissions")).containsExactly("overview", "student_management");
        assertThat(claims.getBooleanClaim("profile_completed")).isFalse();
        assertThat(claims.getStringClaim("legacy_uid")).isEqualTo("fb-staff-b");
        // Not in the token, by decision: they are in the login body and GET /internal/users/{id}.
        assertThat(claims.getClaims()).doesNotContainKeys("custom_role_id", "approval_status");
    }

    @Test
    void createDefaultsPerRole() throws Exception {
        create("""
                {"legacy_uid":"fb-root-c","email":"root-c@example.com","first_name":"Root","role":"super_admin"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("super_admin"))
                .andExpect(jsonPath("$.profile_completed").value(true))
                .andExpect(jsonPath("$.approval_status").doesNotExist());
        create("""
                {"legacy_uid":"fb-eval-c","email":"eval-c@nxtwave.co.in","first_name":"Eval","role":"evaluator"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.approval_status").value("pending"))
                .andExpect(jsonPath("$.profile_completed").value(true));
        create("""
                {"legacy_uid":"fb-eval-c2","email":"eval-c2@nxtwave.co.in","first_name":"Eval","role":"Evaluator",
                 "approval_status":"APPROVED"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.approval_status").value("approved"));
        create("""
                {"legacy_uid":"fb-student-c","email":"student-c@example.com","first_name":"Stu","role":"student"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.approval_status").value("approved"))
                .andExpect(jsonPath("$.profile_completed").value(false));
        // The built-in admin role id makes an Admin; staff never have an approval status.
        create("""
                {"legacy_uid":"fb-admin-c","email":"admin-c@example.com","first_name":"Adm","role":"custom",
                 "custom_role_id":"admin","approval_status":"approved","profile_completed":true}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("admin"))
                .andExpect(jsonPath("$.custom_role_id").doesNotExist())
                .andExpect(jsonPath("$.approval_status").doesNotExist())
                .andExpect(jsonPath("$.profile_completed").value(true));
    }

    @Test
    void createErrors() throws Exception {
        new TestAccounts(mvc, users, passwordEncoder).create("taken-d@example.com", UserRole.STUDENT);
        create("""
                {"legacy_uid":"fb-d1","email":"taken-d@example.com","first_name":"X","role":"admin"}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_TAKEN"));
        create("""
                {"legacy_uid":"fb-d2","email":"first-d@example.com","first_name":"X","role":"admin"}""")
                .andExpect(status().isCreated());
        create("""
                {"legacy_uid":"fb-d2","email":"second-d@example.com","first_name":"X","role":"admin"}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("LEGACY_UID_TAKEN"));

        String base = "\"legacy_uid\":\"fb-d3\",\"email\":\"new-d@example.com\",\"first_name\":\"X\"";
        create("{" + base + ",\"role\":\"custom\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("CUSTOM_ROLE_ID_REQUIRED"));
        create("{" + base + ",\"role\":\"custom\",\"custom_role_id\":\"no-such-role\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("ROLE_NOT_FOUND"));
        // The built-in student role can't be given to staff.
        create("{" + base + ",\"custom_role_id\":\"student\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("ROLE_NOT_FOUND"));
        create("{" + base + ",\"role\":\"manager\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("INVALID_ROLE"));
        create("{" + base + ",\"role\":\"admin\",\"custom_role_id\":\"admin\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.message").value("custom_role_id is only for role custom"));
        create("{" + base + ",\"role\":\"evaluator\",\"profile_completed\":false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_NOT_REQUIRED"));
        create("{" + base + ",\"role\":\"evaluator\",\"approval_status\":\"maybe\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("INVALID_APPROVAL_STATUS"));
        create("{" + base + "}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("role: role or custom_role_id is required"));
        create("{" + base + ",\"role\":\"admin\",\"password\":\"short\"}")
                .andExpect(status().isUnprocessableContent());
        create("{\"legacy_uid\":\"" + "x".repeat(129) + "\",\"email\":\"new-d@example.com\",\"first_name\":\"X\",\"role\":\"admin\"}")
                .andExpect(status().isUnprocessableContent());
        mvc.perform(post("/internal/users").contentType(MediaType.APPLICATION_JSON).content("{" + base + ",\"role\":\"admin\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(users.findByEmail("new-d@example.com")).isEmpty();
    }

    @Test
    void createWithoutLegacyUidUsesThisServicesId() throws Exception {
        String body = create("""
                {"email":"no-legacy-j1@example.com","first_name":"No","last_name":"Legacy","role":"admin",
                 "password":"%s"}""".formatted(NEW_PASSWORD))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.legacy_uid").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        assertThat(users.findByEmail("no-legacy-j1@example.com").orElseThrow().getLegacyUid()).isNull();

        // The returned id works in the other calls.
        call(get("/internal/users/" + id), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("no-legacy-j1@example.com"));
        update(id, "{\"first_name\":\"Renamed\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.first_name").value("Renamed"));
        call(put("/internal/users/" + id + "/password"), "{\"password\":\"Another1Pass!\"}")
                .andExpect(status().isNoContent());
        JWTClaimsSet claims = claims(login("no-legacy-j1@example.com", "Another1Pass!")
                .andExpect(status().isOk()).andReturn());
        assertThat(claims.getClaims()).doesNotContainKey("legacy_uid");

        // A blank legacy_uid counts as left out, and users without one don't clash.
        create("""
                {"legacy_uid":"  ","email":"no-legacy-j2@example.com","first_name":"No","role":"admin"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.legacy_uid").doesNotExist());
        create("""
                {"legacy_uid":null,"email":"no-legacy-j3@example.com","first_name":"No","role":"admin"}""")
                .andExpect(status().isCreated());
        assertThat(users.findByEmail("no-legacy-j2@example.com").orElseThrow().getLegacyUid()).isNull();

        call(delete("/internal/users/" + id), null).andExpect(status().isNoContent());
        call(get("/internal/users/" + id), null).andExpect(status().isNotFound());
    }

    @Test
    void createWithLegacyUidKeepsItUnique() throws Exception {
        create("""
                {"legacy_uid":" fb-staff-k ","email":"staff-k1@example.com","first_name":"X","role":"admin"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.legacy_uid").value("fb-staff-k"));
        create("""
                {"legacy_uid":"fb-staff-k","email":"staff-k2@example.com","first_name":"X","role":"admin"}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("LEGACY_UID_TAKEN"));
        assertThat(users.findByEmail("staff-k2@example.com")).isEmpty();
        call(get("/internal/users/fb-staff-k"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("staff-k1@example.com"));
    }

    @Test
    void patchRoleAndStaffProfileFields() throws Exception {
        role("campus-team-e");
        create("""
                {"legacy_uid":"fb-staff-e","email":"staff-e@example.com","first_name":"Staff","role":"admin"}""")
                .andExpect(status().isCreated());

        // custom_role_id alone makes them a custom-role user.
        update("fb-staff-e", """
                {"first_name":"Sita","last_name":"Rao","custom_role_id":"campus-team-e","employee_id":"EMP-E1",
                 "mobile_number":"+919876500011","email_verified":true,"phone_verified":true,"profile_completed":true}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Sita Rao"))
                .andExpect(jsonPath("$.role").value("custom"))
                .andExpect(jsonPath("$.custom_role_id").value("campus-team-e"));

        // GET has what challazo-backend needs for staff.
        call(get("/internal/users/fb-staff-e"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.custom_role_id").value("campus-team-e"))
                .andExpect(jsonPath("$.custom_role_name").value("campus-team-e"))
                .andExpect(jsonPath("$.employee_id").value("EMP-E1"))
                .andExpect(jsonPath("$.mobile_number").value("9876500011"))
                .andExpect(jsonPath("$.email_verified").value(true))
                .andExpect(jsonPath("$.phone_verified").value(true))
                .andExpect(jsonPath("$.profile_completed").value(true))
                .andExpect(jsonPath("$.approval_status").doesNotExist());

        // Fields left out are kept; an empty string clears employee_id and mobile_number.
        update("fb-staff-e", "{\"phone_verified\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employee_id").value("EMP-E1"))
                .andExpect(jsonPath("$.phone_verified").value(false));
        update("fb-staff-e", "{\"employee_id\":\"\",\"mobile_number\":\"\",\"email_verified\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employee_id").doesNotExist())
                .andExpect(jsonPath("$.mobile_number").doesNotExist())
                .andExpect(jsonPath("$.email_verified").value(false));
    }

    @Test
    void patchConflictsAndErrors() throws Exception {
        User other = new TestAccounts(mvc, users, passwordEncoder).create("other-f@example.com", UserRole.EVALUATOR);
        other.setEmployeeId("EMP-F1");
        other.setMobileNo("9876500022");
        users.saveAndFlush(other);
        create("""
                {"legacy_uid":"fb-staff-f","email":"staff-f@example.com","first_name":"Staff","role":"admin"}""")
                .andExpect(status().isCreated());

        update("fb-staff-f", "{\"employee_id\":\"EMP-F1\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("EMPLOYEE_ID_TAKEN"));
        update("fb-staff-f", "{\"mobile_number\":\"9876500022\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("PHONE_TAKEN"));
        update("fb-staff-f", "{\"mobile_number\":\"98765\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("mobile_number: Mobile number must be exactly 10 digits"));
        update("fb-staff-f", "{\"first_name\":\" \"}").andExpect(status().isUnprocessableContent());
        update("fb-staff-f", "{\"custom_role_id\":\"no-such-role\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("ROLE_NOT_FOUND"));
        update("not-a-user", "{\"first_name\":\"X\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("USER_NOT_FOUND"));
        // Nothing from the failed calls was saved.
        User kept = users.findByLegacyUid("fb-staff-f").orElseThrow();
        assertThat(kept.getEmployeeId()).isNull();
        assertThat(kept.getMobileNo()).isNull();
        assertThat(kept.getRole()).isEqualTo(UserRole.ADMIN);
    }

    @Test
    void patchApprovalAndRoleChanges() throws Exception {
        role("campus-team-g");
        User evaluator = new TestAccounts(mvc, users, passwordEncoder).create("eval-g@nxtwave.co.in", UserRole.EVALUATOR);
        jdbc.update("UPDATE users SET approval_status = 'pending' WHERE id = ?", evaluator.getId());
        String id = evaluator.getId().toString().replace("-", "");

        update(id, "{\"approval_status\":\"approved\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approval_status").value("approved"));
        // Approving an approved evaluator is fine.
        update(id, "{\"approval_status\":\"approved\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approval_status").value("approved"));
        login("eval-g@nxtwave.co.in", TestAccounts.PASSWORD).andExpect(status().isOk());
        update(id, "{\"profile_completed\":false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PROFILE_NOT_REQUIRED"));

        // Evaluator to custom-role staff: no approval status. Then back: pending, profile complete.
        update(id, "{\"role\":\"custom\",\"custom_role_id\":\"campus-team-g\",\"profile_completed\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("custom"))
                .andExpect(jsonPath("$.approval_status").doesNotExist())
                .andExpect(jsonPath("$.profile_completed").value(false));
        update(id, "{\"approval_status\":\"pending\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approval_status").doesNotExist());
        update(id, "{\"role\":\"evaluator\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("evaluator"))
                .andExpect(jsonPath("$.custom_role_id").doesNotExist())
                .andExpect(jsonPath("$.approval_status").value("pending"))
                .andExpect(jsonPath("$.profile_completed").value(true));

        User root = new TestAccounts(mvc, users, passwordEncoder).create("root-g@example.com", UserRole.SUPER_ADMIN);
        update(root.getId().toString(), "{\"role\":\"admin\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("SUPER_ADMIN_ROLE_LOCKED"));
        update(root.getId().toString(), "{\"first_name\":\"Rooted\",\"role\":\"super_admin\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.first_name").value("Rooted"));
    }

    @Test
    void disablingSignsOutEverywhere() throws Exception {
        User staff = new TestAccounts(mvc, users, passwordEncoder).create("staff-h@example.com", UserRole.ADMIN);
        Cookie refresh = TestAccounts.refreshCookie(login("staff-h@example.com", TestAccounts.PASSWORD)
                .andExpect(status().isOk()).andReturn());

        update(staff.getId().toString(), "{\"is_active\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_active").value(false));
        mvc.perform(post("/auth/refresh").cookie(refresh)).andExpect(status().isUnauthorized());
        login("staff-h@example.com", TestAccounts.PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("ACCOUNT_DISABLED"));

        update(staff.getId().toString(), "{\"is_active\":true}").andExpect(status().isOk());
        login("staff-h@example.com", TestAccounts.PASSWORD).andExpect(status().isOk());
    }

    @Test
    void setPassword() throws Exception {
        User user = new User("migrated-i@example.com", null, "Migrated", "Staff", UserRole.ADMIN);
        user.setFirebasePassword("lSrfV15cpx95/sZS2W9c9Kp6i/LVgQNDNC/qzrCnh1SAyZvqmZqAjTdn3aoItz+VHjoZilo78198JAdRuid5lQ==",
                "42xEC+ixf3L2lw==");
        user.setLegacyUid("fb-staff-i");
        user.setImportedFromFirebase(true);
        users.saveAndFlush(user);
        Cookie refresh = TestAccounts.refreshCookie(login("migrated-i@example.com", "user1password")
                .andExpect(status().isOk()).andReturn());
        jdbc.update("UPDATE users SET password_hash = NULL, firebase_password_hash = ?, firebase_salt = ? WHERE id = ?",
                "lSrfV15cpx95/sZS2W9c9Kp6i/LVgQNDNC/qzrCnh1SAyZvqmZqAjTdn3aoItz+VHjoZilo78198JAdRuid5lQ==",
                "42xEC+ixf3L2lw==", user.getId());

        call(put("/internal/users/fb-staff-i/password"), "{\"password\":\"%s\"}".formatted(NEW_PASSWORD))
                .andExpect(status().isNoContent());

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT password_hash, firebase_password_hash, firebase_salt FROM users WHERE id = ?", user.getId());
        assertThat(row.get("firebase_password_hash")).isNull();
        assertThat(row.get("firebase_salt")).isNull();
        assertThat(passwordEncoder.matches(NEW_PASSWORD, (String) row.get("password_hash"))).isTrue();
        mvc.perform(post("/auth/refresh").cookie(refresh)).andExpect(status().isUnauthorized());
        login("migrated-i@example.com", "user1password").andExpect(status().isUnauthorized());
        login("migrated-i@example.com", NEW_PASSWORD).andExpect(status().isOk());

        call(put("/internal/users/fb-staff-i/password"), "{\"password\":\"nodigits\"}")
                .andExpect(status().isUnprocessableContent());
        call(put("/internal/users/" + UUID.randomUUID() + "/password"), "{\"password\":\"%s\"}".formatted(NEW_PASSWORD))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("USER_NOT_FOUND"));
    }
}
