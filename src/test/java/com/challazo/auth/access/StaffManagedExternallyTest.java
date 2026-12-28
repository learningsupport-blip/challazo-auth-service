package com.challazo.auth.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.internal.InternalSecretCheck;
import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** STAFF_MANAGED_EXTERNALLY=true: role, staff and evaluator edits are refused; reads and the sync still work. */
@IntegrationTest
@TestPropertySource(properties = "STAFF_MANAGED_EXTERNALLY=true")
class StaffManagedExternallyTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    RoleRepository roles;

    @Autowired
    PasswordEncoder passwordEncoder;

    String token;
    User staffUser;
    User evaluator;

    @BeforeEach
    void setUp() throws Exception {
        TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
        accounts.create("root@example.com", UserRole.SUPER_ADMIN);
        token = accounts.token("root@example.com");
        roles.saveAndFlush(new Role("campus-team", "Campus Team", Set.of("overview"), null));
        staffUser = accounts.create("staff@example.com", UserRole.ADMIN);
        evaluator = accounts.create("eval@nxtwave.co.in", UserRole.EVALUATOR);
        evaluator.setApprovalStatus(ApprovalStatus.PENDING);
        users.saveAndFlush(evaluator);
    }

    private ResultActions admin(MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, TestAccounts.bearer(token));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    private static void refused(ResultActions result) throws Exception {
        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("STAFF_MANAGED_EXTERNALLY"))
                .andExpect(jsonPath("$.detail.message").value(
                        "Roles, staff and evaluators are managed in Challazo. Make this change there."));
    }

    @Test
    void roleAndStaffEditsAreRefused() throws Exception {
        refused(admin(post("/admin/access/roles"), "{\"name\":\"Reviewers\",\"permissions\":[\"overview\"]}"));
        refused(admin(patch("/admin/access/roles/campus-team"), "{\"name\":\"Renamed\"}"));
        refused(admin(delete("/admin/access/roles/campus-team"), null));

        refused(admin(post("/admin/access/users"), """
                {"first_name":"New","last_name":"Staff","email":"new-staff@example.com",
                 "password":"Passw0rd!","role_id":"admin"}"""));
        refused(admin(patch("/admin/access/users/" + staffUser.getId()),
                "{\"first_name\":\"A\",\"last_name\":\"B\",\"role_id\":\"campus-team\"}"));
        refused(admin(delete("/admin/access/users/" + staffUser.getId()), null));

        assertThat(roles.findById("campus-team").orElseThrow().getName()).isEqualTo("Campus Team");
        assertThat(roles.findById("reviewers")).isEmpty();
        assertThat(users.findById(staffUser.getId()).orElseThrow().getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(users.findByEmail("new-staff@example.com")).isEmpty();
    }

    @Test
    void evaluatorApproveAndDeleteAreRefused() throws Exception {
        refused(admin(post("/admin/evaluators/" + evaluator.getId() + "/approve"), null));
        refused(admin(delete("/admin/evaluators/" + evaluator.getId()), null));
        User kept = users.findById(evaluator.getId()).orElseThrow();
        assertThat(kept.getApprovalStatus()).isEqualTo(ApprovalStatus.PENDING);
    }

    @Test
    void readsStillWork() throws Exception {
        admin(get("/admin/access/roles"), null).andExpect(status().isOk());
        admin(get("/admin/access/users"), null).andExpect(status().isOk());
        admin(get("/admin/access/permissions"), null).andExpect(status().isOk());
        admin(get("/admin/evaluators"), null).andExpect(status().isOk());
        admin(get("/admin/evaluators/" + evaluator.getId()), null).andExpect(status().isOk());
    }

    @Test
    void theInternalSyncStillWorks() throws Exception {
        mvc.perform(put("/internal/roles/reviewers")
                        .header(InternalSecretCheck.HEADER, "test-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Reviewers\",\"permissions\":[\"overview\"]}"))
                .andExpect(status().isCreated());
        mvc.perform(patch("/internal/users/" + evaluator.getId())
                        .header(InternalSecretCheck.HEADER, "test-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approval_status\":\"approved\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approval_status").value("approved"));
        mvc.perform(delete("/internal/users/" + staffUser.getId())
                        .header(InternalSecretCheck.HEADER, "test-internal-secret"))
                .andExpect(status().isNoContent());
    }

    @Test
    void cloudBuildTurnsItOn() throws Exception {
        String cloudbuild = Files.readString(Path.of("cloudbuild.yaml"));
        assertThat(cloudbuild).contains("_STAFF_MANAGED_EXTERNALLY: 'true'")
                .contains("STAFF_MANAGED_EXTERNALLY=${_STAFF_MANAGED_EXTERNALLY}");
    }
}
