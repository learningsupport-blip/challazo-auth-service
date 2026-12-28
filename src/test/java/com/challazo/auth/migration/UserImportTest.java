package com.challazo.auth.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import com.challazo.auth.TestAccounts;
import com.challazo.auth.TestcontainersConfiguration;
import com.challazo.auth.internal.InternalSecretCheck;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * POST /internal/users/import, with every request committing for real (each user is saved in a
 * transaction of its own, which an {@code @IntegrationTest}'s rolled-back transaction would hide).
 * Shares its context and database with FirebasePasswordLoginTest, so every test uses its own
 * emails, legacy_uids and mobile numbers.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "test.isolated-context=user-migration")
class UserImportTest {

    static final String SECRET = "test-internal-secret";

    // The sample account from github.com/firebase/scrypt; the test config has its hash parameters.
    static final String SALT = "42xEC+ixf3L2lw==";
    static final String PASSWORD = "user1password";
    static final String HASH =
            "lSrfV15cpx95/sZS2W9c9Kp6i/LVgQNDNC/qzrCnh1SAyZvqmZqAjTdn3aoItz+VHjoZilo78198JAdRuid5lQ==";

    // Catalog in Challazo's form (32 hex characters), as the catalog sync would have stored it.
    static final String NIAT_PRODUCT = "a1b2c3d4e5f60718293a4b5c6d7e8f90";
    static final String ACADEMY_PRODUCT = "b1b2c3d4e5f60718293a4b5c6d7e8f91";
    static final String CAMPUS = "c1b2c3d4e5f60718293a4b5c6d7e8f92";
    static final String OTHER_CAMPUS = "d1b2c3d4e5f60718293a4b5c6d7e8f93";
    static final String BATCH = "e1b2c3d4e5f60718293a4b5c6d7e8f94";
    static final String OTHER_BATCH = "f1b2c3d4e5f60718293a4b5c6d7e8f95";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JwtDecoder jwtDecoder;

    @Autowired
    JsonMapper json;

    @BeforeEach
    void catalog() {
        jdbc.update("INSERT INTO products (id, name, category) VALUES (?, 'NIAT Import', 'NIAT') ON CONFLICT DO NOTHING",
                uuid(NIAT_PRODUCT));
        jdbc.update("INSERT INTO products (id, name, category) VALUES (?, 'Academy Import', 'NON_NIAT') "
                + "ON CONFLICT DO NOTHING", uuid(ACADEMY_PRODUCT));
        jdbc.update("INSERT INTO universities (id, name, location) VALUES (?, 'NIAT Import Campus', 'Hyderabad') "
                + "ON CONFLICT DO NOTHING", uuid(CAMPUS));
        jdbc.update("INSERT INTO universities (id, name, location) VALUES (?, 'NIAT Other Campus', 'Pune') "
                + "ON CONFLICT DO NOTHING", uuid(OTHER_CAMPUS));
        jdbc.update("INSERT INTO batches (id, university_id, name, total_students) VALUES (?, ?, '2024-2028', 100) "
                + "ON CONFLICT DO NOTHING", uuid(BATCH), uuid(CAMPUS));
        jdbc.update("INSERT INTO batches (id, university_id, name, total_students) VALUES (?, ?, '2025-2029', 100) "
                + "ON CONFLICT DO NOTHING", uuid(OTHER_BATCH), uuid(OTHER_CAMPUS));
        jdbc.update("INSERT INTO roles (id, name, key) VALUES ('campus-team', 'Campus Team', 'campus-team') "
                + "ON CONFLICT DO NOTHING");
        jdbc.update("INSERT INTO role_permissions (role_id, permission_key) VALUES ('campus-team', 'student_management') "
                + "ON CONFLICT DO NOTHING");
    }

    static UUID uuid(String hex) {
        return UUID.fromString(hex.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"));
    }

    /** A Firebase user with the sample password and nothing else. */
    static Map<String, Object> user(String legacyUid, String email) {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("legacy_uid", legacyUid);
        user.put("email", email);
        user.put("firebase_password_hash", HASH);
        user.put("firebase_salt", SALT);
        return user;
    }

    static Map<String, Object> with(Map<String, Object> user, Object... pairs) {
        for (int i = 0; i < pairs.length; i += 2) {
            user.put((String) pairs[i], pairs[i + 1]);
        }
        return user;
    }

    ResultActions importUsers(List<Map<String, Object>> batch) throws Exception {
        return mvc.perform(post("/internal/users/import").header(InternalSecretCheck.HEADER, SECRET)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("users", batch))));
    }

    Map<String, Object> row(String legacyUid) {
        return jdbc.queryForMap("SELECT * FROM users WHERE legacy_uid = ?", legacyUid);
    }

    ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    @Test
    void importsEveryRole() throws Exception {
        String body = importUsers(List.of(
                with(user("uid-r-student", "R.Student@Example.com"), "first_name", "Asha", "last_name", "Rao",
                        "role", "student", "product_id", NIAT_PRODUCT, "university_id", CAMPUS,
                        "batch_id", uuid(BATCH).toString(), "niat_id", "NIAT-R-1", "mobile_number", "+919876500101",
                        "profile_completed", true, "approval_status", "approved", "is_active", true,
                        "created_at", "2025-03-04T10:15:30+05:30"),
                with(user("uid-r-eval", "r.eval@nxtwave.co.in"), "first_name", "Eva", "role", "evaluator",
                        "approval_status", "pending", "mobile_number", "9876500102"),
                with(user("uid-r-admin", "r.admin@example.com"), "first_name", "Adi", "role", "admin",
                        "profile_completed", false),
                with(user("uid-r-super", "r.super@example.com"), "first_name", "Sue", "role", "super_admin"),
                with(user("uid-r-custom-name", "r.custom1@example.com"), "role", "Campus Team"),
                with(user("uid-r-custom-key", "r.custom2@example.com"), "role", "campus-team"),
                with(user("uid-r-custom-id", "r.custom3@example.com"), "role", "custom", "custom_role_id", "campus-team"),
                with(user("uid-r-off", "r.off@example.com"), "role", "student", "product_id", ACADEMY_PRODUCT,
                        "is_active", false, "created_at", "1700000000000")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(8))
                .andExpect(jsonPath("$.created").value(8))
                .andExpect(jsonPath("$.updated").value(0))
                .andExpect(jsonPath("$.matched_existing").value(0))
                .andExpect(jsonPath("$.skipped").value(0))
                .andExpect(jsonPath("$.problems.length()").value(0))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(HASH).doesNotContain(SALT);

        Map<String, Object> student = row("uid-r-student");
        assertThat(student.get("email")).isEqualTo("r.student@example.com");
        assertThat(student.get("first_name")).isEqualTo("Asha");
        assertThat(student.get("role")).isEqualTo("student");
        assertThat(student.get("product_id")).isEqualTo(uuid(NIAT_PRODUCT));
        assertThat(student.get("university_id")).isEqualTo(uuid(CAMPUS));
        assertThat(student.get("batch_id")).isEqualTo(uuid(BATCH));
        assertThat(student.get("university_name")).isEqualTo("NIAT Import Campus");
        assertThat(student.get("batch_name")).isEqualTo("2024-2028");
        assertThat(student.get("college_type")).isEqualTo("NIAT");
        assertThat(student.get("niat_id")).isEqualTo("NIAT-R-1");
        assertThat(student.get("mobile_no")).isEqualTo("9876500101");
        assertThat(student.get("is_nxtwave_student")).isEqualTo(true);
        assertThat(student.get("profile_completed")).isEqualTo(true);
        assertThat(student.get("approval_status")).isEqualTo("approved");
        assertThat(student.get("imported_from_firebase")).isEqualTo(true);
        assertThat(student.get("password_hash")).isNull();
        assertThat(student.get("firebase_password_hash")).isEqualTo(HASH);
        assertThat(student.get("firebase_salt")).isEqualTo(SALT);
        assertThat(((java.sql.Timestamp) student.get("created_at")).toInstant())
                .isEqualTo(Instant.parse("2025-03-04T04:45:30Z"));

        assertThat(row("uid-r-eval").get("role")).isEqualTo("evaluator");
        assertThat(row("uid-r-eval").get("approval_status")).isEqualTo("pending");
        assertThat(row("uid-r-admin").get("role")).isEqualTo("admin");
        assertThat(row("uid-r-admin").get("approval_status")).isNull();
        assertThat(row("uid-r-admin").get("profile_completed")).isEqualTo(false);
        assertThat(row("uid-r-super").get("role")).isEqualTo("super_admin");
        for (String uid : List.of("uid-r-custom-name", "uid-r-custom-key", "uid-r-custom-id")) {
            assertThat(row(uid).get("role")).isEqualTo("custom");
            assertThat(row(uid).get("custom_role_id")).isEqualTo("campus-team");
        }
        Map<String, Object> off = row("uid-r-off");
        assertThat(off.get("is_active")).isEqualTo(false);
        assertThat(off.get("university_id")).isNull();
        assertThat(((java.sql.Timestamp) off.get("created_at")).toInstant()).isEqualTo(Instant.ofEpochMilli(1700000000000L));

        // The custom role's permissions come from the roles tables.
        mvc.perform(get("/internal/users/uid-r-custom-name").header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.custom_role_name").value("Campus Team"))
                .andExpect(jsonPath("$.permissions[0]").value("student_management"))
                .andExpect(jsonPath("$.legacy_uid").value("uid-r-custom-name"));
    }

    @Test
    void migratedUserLogsInWithTheFirebasePassword() throws Exception {
        importUsers(List.of(with(user("uid-login", "login@example.com"), "first_name", "Lee", "role", "student",
                "product_id", ACADEMY_PRODUCT, "profile_completed", true)))
                .andExpect(jsonPath("$.created").value(1));
        String token = JsonPath.read(login("login@example.com", PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.access_token");
        assertThat(jwtDecoder.decode(token).getClaimAsString("legacy_uid")).isEqualTo("uid-login");
        assertThat(row("uid-login").get("firebase_password_hash")).isNull();
        assertThat(passwordEncoder.matches(PASSWORD, (String) row("uid-login").get("password_hash"))).isTrue();

        // Importing again never puts the Firebase hash back over the BCrypt password.
        importUsers(List.of(with(user("uid-login", "login@example.com"), "first_name", "Lee")))
                .andExpect(jsonPath("$.updated").value(1))
                .andExpect(jsonPath("$.problems.length()").value(0));
        assertThat(row("uid-login").get("firebase_password_hash")).isNull();
        assertThat(passwordEncoder.matches(PASSWORD, (String) row("uid-login").get("password_hash"))).isTrue();
        login("login@example.com", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void runningTwiceUpdatesInsteadOfDuplicating() throws Exception {
        List<Map<String, Object>> batch = List.of(
                with(user("uid-twice-1", "twice1@example.com"), "first_name", "One", "role", "student",
                        "product_id", ACADEMY_PRODUCT),
                with(user("uid-twice-2", "twice2@example.com"), "first_name", "Two", "role", "evaluator"));
        importUsers(batch).andExpect(jsonPath("$.created").value(2));
        UUID first = (UUID) row("uid-twice-1").get("id");

        importUsers(batch)
                .andExpect(jsonPath("$.created").value(0))
                .andExpect(jsonPath("$.updated").value(2))
                .andExpect(jsonPath("$.skipped").value(0));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE legacy_uid LIKE 'uid-twice-%'", Long.class))
                .isEqualTo(2);

        // Found by legacy_uid: a new email and name are taken over, the same row is kept.
        importUsers(List.of(with(user("uid-twice-1", "twice1-new@example.com"), "first_name", "Uno")))
                .andExpect(jsonPath("$.updated").value(1));
        assertThat(row("uid-twice-1").get("id")).isEqualTo(first);
        assertThat(row("uid-twice-1").get("email")).isEqualTo("twice1-new@example.com");
        assertThat(row("uid-twice-1").get("first_name")).isEqualTo("Uno");
        // Fields the import leaves out keep their values.
        assertThat(row("uid-twice-1").get("product_id")).isEqualTo(uuid(ACADEMY_PRODUCT));

        // Same email under another legacy_uid: not a second account.
        importUsers(List.of(user("uid-twice-other", "twice2@example.com")))
                .andExpect(jsonPath("$.skipped").value(1))
                .andExpect(jsonPath("$.problems[0].legacy_uid").value("uid-twice-other"))
                .andExpect(jsonPath("$.problems[0].result").value("skipped"))
                .andExpect(jsonPath("$.problems[0].reason").value("email twice2@example.com already belongs to another legacy_uid"));
    }

    @Test
    void existingUserMatchedByEmailKeepsTheirPassword() throws Exception {
        TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
        User superAdmin = accounts.create("boss@example.com", UserRole.SUPER_ADMIN);
        User admin = accounts.create("keeper@example.com", UserRole.ADMIN);
        User promoted = accounts.create("promoted@example.com", UserRole.ADMIN);
        String bcrypt = superAdmin.getPasswordHash();

        List<Map<String, Object>> batch = List.of(
                with(user("uid-boss", "Boss@Example.com"), "role", "super_admin", "first_name", "Firebase Name"),
                with(user("uid-keeper", "keeper@example.com"), "role", "student", "product_id", ACADEMY_PRODUCT),
                with(user("uid-promoted", "promoted@example.com"), "role", "super_admin"));
        importUsers(batch)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matched_existing").value(3))
                .andExpect(jsonPath("$.created").value(0))
                .andExpect(jsonPath("$.problems.length()").value(3))
                .andExpect(jsonPath("$.problems[0].result").value("matched_existing"))
                .andExpect(jsonPath("$.problems[0].email").value("boss@example.com"))
                .andExpect(jsonPath("$.problems[2].reason").value(org.hamcrest.Matchers.containsString("made them super_admin")));

        Map<String, Object> boss = row("uid-boss");
        assertThat(boss.get("id")).isEqualTo(superAdmin.getId());
        assertThat(boss.get("password_hash")).isEqualTo(bcrypt);
        assertThat(boss.get("firebase_password_hash")).isNull();
        assertThat(boss.get("first_name")).isEqualTo("Test");
        assertThat(boss.get("imported_from_firebase")).isEqualTo(false);
        Map<String, Object> keeper = row("uid-keeper");
        assertThat(keeper.get("id")).isEqualTo(admin.getId());
        assertThat(keeper.get("role")).isEqualTo("admin");
        assertThat(keeper.get("product_id")).isNull();
        assertThat(row("uid-promoted").get("id")).isEqualTo(promoted.getId());
        assertThat(row("uid-promoted").get("role")).isEqualTo("super_admin");

        // Their own password still works, and the token now carries the Firebase user ID.
        String token = JsonPath.read(login("boss@example.com", TestAccounts.PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.access_token");
        assertThat(jwtDecoder.decode(token).getClaimAsString("legacy_uid")).isEqualTo("uid-boss");
        login("boss@example.com", PASSWORD).andExpect(status().isUnauthorized());

        // Running it again changes nothing for them.
        importUsers(batch).andExpect(jsonPath("$.matched_existing").value(3)).andExpect(jsonPath("$.updated").value(0));
        assertThat(row("uid-keeper").get("role")).isEqualTo("admin");
        assertThat(row("uid-boss").get("password_hash")).isEqualTo(bcrypt);
    }

    @Test
    void missingOrWrongCatalogIdsSkipTheUser() throws Exception {
        importUsers(List.of(
                with(user("uid-cat-product", "cat1@example.com"), "product_id", "00000000000000000000000000000001"),
                with(user("uid-cat-campus", "cat2@example.com"), "university_id", "0000000000000000000000000000abcd"),
                with(user("uid-cat-batch", "cat3@example.com"), "university_id", CAMPUS, "batch_id", OTHER_BATCH),
                with(user("uid-cat-bad", "cat4@example.com"), "product_id", "niat"),
                with(user("uid-cat-ok", "cat5@example.com"), "batch_id", OTHER_BATCH)))
                .andExpect(jsonPath("$.skipped").value(4))
                .andExpect(jsonPath("$.created").value(1))
                .andExpect(jsonPath("$.problems[0].reason")
                        .value("product_id 00000000000000000000000000000001 not found (run the catalog sync first)"))
                .andExpect(jsonPath("$.problems[1].reason").value(org.hamcrest.Matchers.startsWith("university_id")))
                .andExpect(jsonPath("$.problems[2].reason").value(
                        "batch_id " + OTHER_BATCH + " is not a batch of university_id " + CAMPUS))
                .andExpect(jsonPath("$.problems[3].reason").value("product_id niat is not a valid ID"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE legacy_uid LIKE 'uid-cat-%'", Long.class))
                .isEqualTo(1);
        // A batch without a campus takes the batch's campus.
        assertThat(row("uid-cat-ok").get("university_id")).isEqualTo(uuid(OTHER_CAMPUS));
    }

    @Test
    void mobileNumbers() throws Exception {
        new TestAccounts(mvc, users, passwordEncoder).create("phone-owner@example.com", UserRole.STUDENT);
        jdbc.update("UPDATE users SET mobile_no = '9876500299' WHERE email = 'phone-owner@example.com'");

        importUsers(List.of(
                with(user("uid-m-plus", "m1@example.com"), "mobile_number", "+919876500201"),
                with(user("uid-m-plain", "m2@example.com"), "mobile_no", "9876500202"),
                with(user("uid-m-short", "m3@example.com"), "mobile_number", "98765"),
                with(user("uid-m-spaces", "m4@example.com"), "mobile_number", "+91 98765 00204"),
                with(user("uid-m-taken", "m5@example.com"), "mobile_number", "+919876500299")))
                .andExpect(jsonPath("$.created").value(5))
                .andExpect(jsonPath("$.problems.length()").value(3))
                .andExpect(jsonPath("$.problems[0].legacy_uid").value("uid-m-short"))
                .andExpect(jsonPath("$.problems[0].result").value("created"))
                .andExpect(jsonPath("$.problems[0].reason")
                        .value("mobile_number 98765 is not 10 digits after removing +91; saved without a mobile number"))
                .andExpect(jsonPath("$.problems[1].legacy_uid").value("uid-m-spaces"))
                .andExpect(jsonPath("$.problems[2].reason")
                        .value("mobile_number 9876500299 belongs to another user; saved without a mobile number"));
        assertThat(row("uid-m-plus").get("mobile_no")).isEqualTo("9876500201");
        assertThat(row("uid-m-plain").get("mobile_no")).isEqualTo("9876500202");
        assertThat(row("uid-m-short").get("mobile_no")).isNull();
        assertThat(row("uid-m-taken").get("mobile_no")).isNull();
    }

    @Test
    void usersWithoutAPasswordHash() throws Exception {
        Map<String, Object> phoneOnly = new LinkedHashMap<>(Map.of("legacy_uid", "uid-nohash", "email",
                "nohash@example.com", "role", "student", "mobile_number", "+919876500301"));
        importUsers(List.of(phoneOnly,
                with(user("uid-halfhash", "halfhash@example.com"), "firebase_salt", null),
                with(user("uid-badhash", "badhash@example.com"), "firebase_password_hash", "***not base64***")))
                .andExpect(jsonPath("$.created").value(3))
                .andExpect(jsonPath("$.problems[0].reason")
                        .value("no password hash; imported without a password (can't log in until a password is set)"))
                .andExpect(jsonPath("$.problems[1].reason").value(org.hamcrest.Matchers.containsString("missing or not base64")))
                .andExpect(jsonPath("$.problems[2].reason").value(org.hamcrest.Matchers.containsString("missing or not base64")));
        assertThat(row("uid-nohash").get("password_hash")).isNull();
        assertThat(row("uid-nohash").get("firebase_password_hash")).isNull();
        assertThat(row("uid-halfhash").get("firebase_password_hash")).isNull();
        login("nohash@example.com", PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void loginOnlyUsersBecomeStudentsWithAProfileToComplete() throws Exception {
        importUsers(List.of(with(user("uid-loginonly", "loginonly@example.com"), "first_name", "New")))
                .andExpect(jsonPath("$.created").value(1))
                .andExpect(jsonPath("$.problems.length()").value(0));
        Map<String, Object> row = row("uid-loginonly");
        assertThat(row.get("role")).isEqualTo("student");
        assertThat(row.get("profile_completed")).isEqualTo(false);
        assertThat(row.get("approval_status")).isEqualTo("approved");
        assertThat(row.get("product_id")).isNull();
        login("loginonly@example.com", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile_completed").value(false));
    }

    @Test
    void usersThatCantBeImported() throws Exception {
        Map<String, Object> noUid = user(null, "nouid@example.com");
        importUsers(List.of(noUid,
                user("uid-noemail", null),
                user("uid-bademail", "not-an-email"),
                with(user("uid-badrole", "badrole@example.com"), "role", "Night Watch"),
                with(user("uid-custom-noid", "customnoid@example.com"), "role", "custom"),
                with(user("uid-longname", "longname@example.com"), "first_name", "x".repeat(51))))
                .andExpect(jsonPath("$.skipped").value(6))
                .andExpect(jsonPath("$.problems[0].reason").value("legacy_uid is required"))
                .andExpect(jsonPath("$.problems[1].reason").value("email is required"))
                .andExpect(jsonPath("$.problems[2].reason").value("email is not valid"))
                .andExpect(jsonPath("$.problems[3].reason").value("unknown role: Night Watch"))
                .andExpect(jsonPath("$.problems[4].reason").value("role custom needs custom_role_id"))
                .andExpect(jsonPath("$.problems[5].reason").value("first_name is longer than 50 characters"));
    }

    @Test
    void niatIdHeldByAnotherUserIsLeftOut() throws Exception {
        importUsers(List.of(with(user("uid-niat-1", "niat1@example.com"), "niat_id", "NIAT-DUP")))
                .andExpect(jsonPath("$.created").value(1));
        importUsers(List.of(with(user("uid-niat-2", "niat2@example.com"), "niat_id", "NIAT-DUP")))
                .andExpect(jsonPath("$.created").value(1))
                .andExpect(jsonPath("$.problems[0].reason")
                        .value("niat_id NIAT-DUP belongs to another user; saved without a NIAT ID"));
        assertThat(row("uid-niat-2").get("niat_id")).isNull();
    }

    @Test
    void staffProfileFields() throws Exception {
        String body = importUsers(List.of(
                with(user("uid-staff-1", "staff1@example.com"), "role", "campus-team", "employee_id", "EMP-S-1",
                        "phone_verified", true, "profile_completed", true, "mobile_number", "9876500391"),
                with(user("uid-staff-2", "staff2@example.com"), "role", "admin", "employee_id", "EMP-S-1",
                        "profile_completed", false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(2))
                .andExpect(jsonPath("$.problems.length()").value(1))
                .andExpect(jsonPath("$.problems[0].legacy_uid").value("uid-staff-2"))
                .andExpect(jsonPath("$.problems[0].reason")
                        .value("employee_id EMP-S-1 belongs to another user; saved without an employee ID"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(HASH);

        Map<String, Object> custom = row("uid-staff-1");
        assertThat(custom.get("role")).isEqualTo("custom");
        assertThat(custom.get("custom_role_id")).isEqualTo("campus-team");
        assertThat(custom.get("employee_id")).isEqualTo("EMP-S-1");
        assertThat(custom.get("phone_verified")).isEqualTo(true);
        assertThat(custom.get("profile_completed")).isEqualTo(true);
        assertThat(custom.get("approval_status")).isNull();

        // Admin and custom-role staff can arrive with their profile still to do.
        Map<String, Object> admin = row("uid-staff-2");
        assertThat(admin.get("employee_id")).isNull();
        assertThat(admin.get("profile_completed")).isEqualTo(false);
        assertThat(admin.get("phone_verified")).isEqualTo(false);

        // Updating with phone_verified left out keeps it.
        importUsers(List.of(with(user("uid-staff-1", "staff1@example.com"), "first_name", "Renamed")))
                .andExpect(jsonPath("$.updated").value(1));
        assertThat(row("uid-staff-1").get("phone_verified")).isEqualTo(true);
        assertThat(row("uid-staff-1").get("employee_id")).isEqualTo("EMP-S-1");
    }

    @Test
    void superAdminsAndEvaluatorsCountAsComplete() throws Exception {
        importUsers(List.of(
                with(user("uid-complete-1", "complete-root@example.com"), "role", "super_admin"),
                with(user("uid-complete-2", "complete-eval@nxtwave.co.in"), "role", "evaluator",
                        "employee_id", "EMP-E-9"),
                with(user("uid-complete-3", "complete-eval2@nxtwave.co.in"), "role", "evaluator",
                        "profile_completed", false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(3))
                .andExpect(jsonPath("$.problems.length()").value(1))
                .andExpect(jsonPath("$.problems[0].legacy_uid").value("uid-complete-3"))
                .andExpect(jsonPath("$.problems[0].reason").value(
                        "profile_completed false ignored: evaluator accounts have no profile setup, so they count as complete"));
        assertThat(row("uid-complete-1").get("profile_completed")).isEqualTo(true);
        assertThat(row("uid-complete-2").get("profile_completed")).isEqualTo(true);
        assertThat(row("uid-complete-2").get("employee_id")).isEqualTo("EMP-E-9");
        assertThat(row("uid-complete-3").get("profile_completed")).isEqualTo(true);
    }

    @Test
    void createdAtForms() {
        assertThat(UserImportService.parseInstant("2025-03-04T10:15:30Z")).contains(Instant.parse("2025-03-04T10:15:30Z"));
        assertThat(UserImportService.parseInstant("2025-03-04T10:15:30")).contains(Instant.parse("2025-03-04T04:45:30Z"));
        assertThat(UserImportService.parseInstant("1700000000")).contains(Instant.ofEpochSecond(1700000000L));
        assertThat(UserImportService.parseInstant("yesterday")).isEmpty();
    }

    @Test
    void limitsAndSecret() throws Exception {
        List<Map<String, Object>> tooMany = new ArrayList<>();
        for (int i = 0; i < 501; i++) {
            tooMany.add(user("uid-many-" + i, "many" + i + "@example.com"));
        }
        importUsers(tooMany).andExpect(status().isUnprocessableContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE legacy_uid LIKE 'uid-many-%'", Long.class))
                .isZero();

        mvc.perform(post("/internal/users/import").contentType(MediaType.APPLICATION_JSON).content("{\"users\":[]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
        mvc.perform(post("/internal/users/import").header(InternalSecretCheck.HEADER, SECRET)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnprocessableContent());
        // A user token is no substitute for the secret.
        mvc.perform(post("/internal/users/import").header(HttpHeaders.AUTHORIZATION, "Bearer x")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"users\":[]}"))
                .andExpect(status().isUnauthorized());
    }
}
