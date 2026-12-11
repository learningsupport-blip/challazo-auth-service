package com.challazo.auth.admin;

import static com.challazo.auth.TestAccounts.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.product.ProductRepository;
import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** /admin/overview, /admin/users, export, /admin/user/{id} and /admin/evaluators. */
@IntegrationTest
class AdminUsersTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    ProductRepository products;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManager em;

    TestAccounts accounts;
    String admin;
    String superAdmin;

    @BeforeEach
    void setUp() throws Exception {
        accounts = new TestAccounts(mvc, users, passwordEncoder);
        accounts.create("admin@example.com", UserRole.ADMIN);
        accounts.create("root@example.com", UserRole.SUPER_ADMIN);
        admin = accounts.token("admin@example.com");
        superAdmin = accounts.token("root@example.com");
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    /** created_at a few minutes apart, oldest first. */
    private User user(String email, UserRole role, int minutesAgo) {
        User user = accounts.create(email, role);
        jdbc.update("UPDATE users SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(60L * minutesAgo)), user.getId());
        em.refresh(user);
        return user;
    }

    /** A user with only the given permissions, through a custom role. */
    private String withPermissions(String email, String... permissions) throws Exception {
        String roleId = "role-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("INSERT INTO roles (id, name, key) VALUES (?, ?, ?)", roleId, roleId, roleId);
        for (String permission : permissions) {
            jdbc.update("INSERT INTO role_permissions (role_id, permission_key) VALUES (?, ?)", roleId, permission);
        }
        User user = accounts.create(email, UserRole.ADMIN);
        jdbc.update("UPDATE users SET role = 'custom', custom_role_id = ? WHERE id = ?", roleId, user.getId());
        em.refresh(user);
        return accounts.token(email);
    }

    @Test
    void overviewCountsStudentsAndEvaluators() throws Exception {
        user("s1@example.com", UserRole.STUDENT, 50);
        user("s2@example.com", UserRole.STUDENT, 40);
        user("e1@nxtwave.co.in", UserRole.EVALUATOR, 30);
        for (int i = 0; i < 6; i++) {
            User pending = user("p" + i + "@nxtwave.co.in", UserRole.EVALUATOR, 20 - i);
            pending.setApprovalStatus(ApprovalStatus.PENDING);
            users.saveAndFlush(pending);
        }
        as(admin, get("/admin/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_users").value(9))
                .andExpect(jsonPath("$.student_count").value(2))
                .andExpect(jsonPath("$.evaluator_count").value(7))
                .andExpect(jsonPath("$.pending_count").value(6))
                .andExpect(jsonPath("$.pending_evaluators.length()").value(5))
                .andExpect(jsonPath("$.pending_evaluators[0].email").value("p5@nxtwave.co.in"))
                .andExpect(jsonPath("$.pending_evaluators[0].name").value("Test evaluator"));
    }

    @Test
    void permissionsForOverviewAndLists() throws Exception {
        String overviewOnly = withPermissions("ov@example.com", "overview");
        String batchOnly = withPermissions("batch@example.com", "batch_management");
        as(overviewOnly, get("/admin/overview")).andExpect(status().isOk());
        as(overviewOnly, get("/admin/users")).andExpect(status().isOk());
        as(overviewOnly, get("/admin/evaluators")).andExpect(status().isOk());
        as(overviewOnly, get("/admin/evaluators/pending")).andExpect(status().isOk());
        as(overviewOnly, get("/admin/users/export"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("ADMIN_ACCESS_REQUIRED"))
                .andExpect(jsonPath("$.detail.message").value("Admin access required"));
        as(overviewOnly, get("/admin/evaluators/" + UUID.randomUUID())).andExpect(status().isForbidden());
        as(batchOnly, get("/admin/overview")).andExpect(status().isForbidden());
        as(batchOnly, get("/admin/users")).andExpect(status().isForbidden());

        String students = withPermissions("sm@example.com", "student_management");
        as(students, get("/admin/users/export")).andExpect(status().isOk());
        as(students, get("/admin/user/" + UUID.randomUUID())).andExpect(status().isNotFound());

        accounts.create("st@example.com", UserRole.STUDENT);
        as(accounts.token("st@example.com"), get("/admin/users")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/users")).andExpect(status().isUnauthorized());
    }

    @Test
    void listWithoutPageIsEveryStudentAndEvaluator() throws Exception {
        user("old@example.com", UserRole.STUDENT, 30);
        user("new@nxtwave.co.in", UserRole.EVALUATOR, 10);
        as(admin, get("/admin/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].email").value("new@nxtwave.co.in"))
                .andExpect(jsonPath("$[1].email").value("old@example.com"));
    }

    @Test
    void pageFiltersAndSearch() throws Exception {
        UUID campus = jdbc.queryForObject("INSERT INTO universities (name, location) VALUES ('NIAT Hyd', 'Hyderabad') RETURNING id", UUID.class);
        User a = user("asha@example.com", UserRole.STUDENT, 40);
        a.setMobileNo("+919640198259");
        a.setNiatId("N24H01B0262");
        a.setProduct(products.findByNameIgnoreCase("NIAT").orElseThrow());
        users.saveAndFlush(a);
        jdbc.update("UPDATE users SET university_id = ? WHERE id = ?", campus, a.getId());
        em.refresh(a);
        User b = user("bala@example.com", UserRole.STUDENT, 30);
        b.setProduct(products.findByNameIgnoreCase("General").orElseThrow());
        users.saveAndFlush(b);
        user("eval@nxtwave.co.in", UserRole.EVALUATOR, 20);
        user("c@example.com", UserRole.STUDENT, 10);

        as(admin, get("/admin/users").param("page", "1").param("page_size", "2").param("role", "student"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.page_size").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].email").value("c@example.com"));
        as(admin, get("/admin/users").param("page", "2").param("page_size", "2").param("role", "student"))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].email").value("asha@example.com"));
        as(admin, get("/admin/users").param("page", "9"))
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.page_size").value(15));

        // Search by mobile digits, NIAT id, email.
        as(admin, get("/admin/users").param("page", "1").param("q", "98259"))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].email").value("asha@example.com"));
        as(admin, get("/admin/users").param("page", "1").param("q", "+91 96401 98259"))
                .andExpect(jsonPath("$.total").value(1));
        as(admin, get("/admin/users").param("page", "1").param("q", "n24h01"))
                .andExpect(jsonPath("$.total").value(1));
        as(admin, get("/admin/users").param("page", "1").param("q", "BALA@"))
                .andExpect(jsonPath("$.total").value(1));
        as(admin, get("/admin/users").param("page", "1").param("university_id", campus.toString()))
                .andExpect(jsonPath("$.total").value(1));
        as(admin, get("/admin/users").param("page", "1")
                        .param("product_id", products.findByNameIgnoreCase("General").orElseThrow().getId().toString()))
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].email").value("bala@example.com"));
    }

    @Test
    void listErrors() throws Exception {
        as(admin, get("/admin/users").param("page", "1").param("role", "admin"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("INVALID_ROLE"))
                .andExpect(jsonPath("$.detail.message").value("role must be student or evaluator"));
        as(admin, get("/admin/users").param("page", "1").param("university_id", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.message").value("Unknown university"));
        as(admin, get("/admin/users").param("page", "1").param("product_id", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("UNKNOWN_PRODUCT"))
                .andExpect(jsonPath("$.detail.message").value("Unknown product"));
        as(admin, get("/admin/users").param("page", "1").param("product_id", "x/y"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.message").value("Invalid product id"));
        as(admin, get("/admin/users").param("page", "0"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value(startsWith("page:")));
        as(admin, get("/admin/users").param("page", "1").param("page_size", "101"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(startsWith("page_size:")));
    }

    @Test
    void exportIsCsvOfStudents() throws Exception {
        User a = user("=asha@example.com", UserRole.STUDENT, 20);
        a.setFirstName("Asha, K");
        users.saveAndFlush(a);
        user("eval@nxtwave.co.in", UserRole.EVALUATOR, 10);
        UUID campus = jdbc.queryForObject("INSERT INTO universities (name, location) VALUES ('NIAT Hyd', 'Hyderabad') RETURNING id", UUID.class);

        byte[] body = as(admin, get("/admin/users/export"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, startsWith("text/csv")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        org.hamcrest.Matchers.matchesPattern("attachment; filename=\"students-all-\\d{8}-\\d{4}\\.csv\"")))
                .andReturn().getResponse().getContentAsByteArray();
        String csv = new String(body, StandardCharsets.UTF_8);
        String[] lines = csv.split("\r\n");
        assertThat(lines[0]).startsWith("﻿Student ID,First Name,Last Name,Full Name,Email,Mobile No,")
                .endsWith("Registered At,Last Updated At,Product");
        assertThat(lines).hasSize(2);
        assertThat(lines[1]).contains("\"Asha, K\"").contains(",'=asha@example.com,").contains(",Yes,No,");

        as(admin, get("/admin/users/export").param("university_id", campus.toString()))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("students-niat-hyd-hyderabad-")));
        as(admin, get("/admin/users/export").param("role", "evaluator"))
                .andExpect(status().isOk());
    }

    @Test
    void oneUserGetUpdateDelete() throws Exception {
        User student = accounts.create("one@example.com", UserRole.STUDENT);
        as(admin, get("/admin/user/" + student.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("one@example.com"))
                .andExpect(jsonPath("$.approval_status").value("approved"));
        as(admin, get("/admin/user/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("USER_NOT_FOUND"))
                .andExpect(jsonPath("$.detail.message").value("User not found"));
        as(admin, patch("/admin/user/" + student.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  Asha   Kumari Rao \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.first_name").value("Asha"))
                .andExpect(jsonPath("$.last_name").value("Kumari Rao"))
                .andExpect(jsonPath("$.name").value("Asha Kumari Rao"));
        as(admin, patch("/admin/user/" + student.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" \"}"))
                .andExpect(status().isUnprocessableContent());

        as(admin, delete("/admin/user/" + student.getId()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("SUPER_ADMIN_REQUIRED"))
                .andExpect(jsonPath("$.detail.message").value("Super admin access required"));
        User evaluator = accounts.create("ev@nxtwave.co.in", UserRole.EVALUATOR);
        as(superAdmin, delete("/admin/user/" + evaluator.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("NOT_A_STUDENT"));
        as(superAdmin, delete("/admin/user/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("USER_NOT_FOUND"));
        as(superAdmin, delete("/admin/user/" + student.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("User deleted successfully"));
        assertThat(users.findById(student.getId())).isEmpty();
    }

    @Test
    void evaluators() throws Exception {
        User pending = user("pending@nxtwave.co.in", UserRole.EVALUATOR, 10);
        pending.setApprovalStatus(ApprovalStatus.PENDING);
        users.saveAndFlush(pending);
        User approved = user("approved@nxtwave.co.in", UserRole.EVALUATOR, 20);
        User student = accounts.create("stud@example.com", UserRole.STUDENT);

        as(admin, get("/admin/evaluators")).andExpect(jsonPath("$.length()").value(2));
        as(admin, get("/admin/evaluators").param("approval_status", "approved"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].email").value("approved@nxtwave.co.in"));
        as(admin, get("/admin/evaluators/pending"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].approval_status").value("pending"));
        as(admin, get("/admin/evaluators").param("approval_status", "rejected"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.message").value("approval_status must be pending or approved"));

        as(admin, get("/admin/evaluators/" + approved.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("approved@nxtwave.co.in"));
        as(admin, get("/admin/evaluators/" + student.getId()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("EVALUATOR_NOT_FOUND"))
                .andExpect(jsonPath("$.detail.message").value("Evaluator not found"));

        as(admin, post("/admin/evaluators/" + pending.getId() + "/approve"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approval_status").value("approved"));
        as(admin, post("/admin/evaluators/" + pending.getId() + "/approve"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("ALREADY_APPROVED"))
                .andExpect(jsonPath("$.detail.message").value("Evaluator is already approved"));
        as(admin, post("/admin/evaluators/" + student.getId() + "/approve"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("NOT_AN_EVALUATOR"))
                .andExpect(jsonPath("$.detail.message").value("User is not an evaluator"));
        as(admin, post("/admin/evaluators/" + UUID.randomUUID() + "/approve"))
                .andExpect(status().isNotFound());
        // The approved evaluator can now log in.
        accounts.loginResult("pending@nxtwave.co.in", TestAccounts.PASSWORD);

        as(admin, delete("/admin/evaluators/" + approved.getId()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("SUPER_ADMIN_REQUIRED"));
        as(superAdmin, delete("/admin/evaluators/" + student.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("NOT_AN_EVALUATOR"));
        as(superAdmin, delete("/admin/evaluators/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("EVALUATOR_NOT_FOUND"));
        as(superAdmin, delete("/admin/evaluators/" + approved.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("User deleted successfully"));
    }
}
