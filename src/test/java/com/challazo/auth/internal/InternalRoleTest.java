package com.challazo.auth.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Set;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.access.Role;
import com.challazo.auth.access.RoleRepository;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** /internal/roles: roles from challazo-backend, with its role ids used as given. */
@IntegrationTest
class InternalRoleTest {

    static final String SECRET = InternalUserTest.SECRET;

    @Autowired
    MockMvc mvc;

    @Autowired
    RoleRepository roles;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManager em;

    ResultActions call(MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header(InternalSecretCheck.HEADER, SECRET);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    ResultActions putRole(String id, String body) throws Exception {
        return call(put("/internal/roles/" + id), body);
    }

    List<String> permissions(String roleId) {
        em.flush();
        return jdbc.queryForList("SELECT permission_key FROM role_permissions WHERE role_id = ? ORDER BY permission_key",
                String.class, roleId);
    }

    /** A custom-role user on this role. */
    User staffOn(String roleId, String email) {
        User user = new TestAccounts(mvc, users, passwordEncoder).create(email, UserRole.ADMIN);
        user.setRole(UserRole.CUSTOM);
        user.setCustomRoleId(roleId);
        return users.saveAndFlush(user);
    }

    @Test
    void putCreatesThenUpdatesWithTheIdAsGiven() throws Exception {
        // The id is not a slug of the name: it is kept exactly.
        putRole("Campus_Team-2", "{\"name\":\"Campus Team\",\"permissions\":[\"overview\",\"student_management\"]}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("Campus_Team-2"))
                .andExpect(jsonPath("$.key").value("Campus_Team-2"))
                .andExpect(jsonPath("$.name").value("Campus Team"))
                .andExpect(jsonPath("$.built_in").value(false))
                .andExpect(jsonPath("$.permissions.length()").value(2));
        assertThat(roles.findById("campus-team")).isEmpty();

        putRole("Campus_Team-2", "{\"name\":\"Campus Crew\",\"permissions\":[\"batch_management\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Campus Crew"))
                .andExpect(jsonPath("$.permissions[0]").value("batch_management"));
        assertThat(permissions("Campus_Team-2")).containsExactly("batch_management");
    }

    @Test
    void putChecksPermissionsAndBody() throws Exception {
        putRole("reviewers", "{\"name\":\"Reviewers\",\"permissions\":[\"overview\",\"launch_rockets\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("UNKNOWN_PERMISSION"))
                .andExpect(jsonPath("$.detail.message").value("Unknown permission: launch_rockets"));
        assertThat(roles.findById("reviewers")).isEmpty();
        // Super Admin areas can't be given to a role.
        putRole("reviewers", "{\"name\":\"Reviewers\",\"permissions\":[\"role_management\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("UNKNOWN_PERMISSION"));
        putRole("reviewers", "{\"name\":\" \",\"permissions\":[]}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"));
        putRole("reviewers", "{\"name\":\"Reviewers\"}")
                .andExpect(status().isUnprocessableContent());
        putRole("x".repeat(81), "{\"name\":\"Long\",\"permissions\":[]}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(
                        "id: Role id must be 1 to 80 characters with no spaces around it"));
    }

    @Test
    void builtInAndReservedIdsAreRefused() throws Exception {
        for (String id : List.of("admin", "student")) {
            putRole(id, "{\"name\":\"X\",\"permissions\":[]}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail.code").value("ROLE_BUILTIN"));
        }
        for (String id : List.of("super_admin", "evaluator", "custom", "Custom")) {
            putRole(id, "{\"name\":\"X\",\"permissions\":[]}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail.code").value("ROLE_RESERVED"));
        }
        assertThat(roles.findById("admin").orElseThrow().getName()).isEqualTo("Admin");
    }

    @Test
    void secretIsRequired() throws Exception {
        mvc.perform(put("/internal/roles/reviewers").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Reviewers\",\"permissions\":[]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
        mvc.perform(delete("/internal/roles/reviewers").header(InternalSecretCheck.HEADER, "wrong"))
                .andExpect(status().isUnauthorized());
        assertThat(roles.findById("reviewers")).isEmpty();
    }

    @Test
    void renameMovesItsUsers() throws Exception {
        roles.saveAndFlush(new Role("campus-team", "Campus Team", Set.of("overview"), null));
        User staff = staffOn("campus-team", "crew@example.com");

        call(post("/internal/roles/campus-team/rename"), "{\"new_id\":\"campus-crew\",\"name\":\"Campus Crew\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("campus-crew"))
                .andExpect(jsonPath("$.name").value("Campus Crew"))
                .andExpect(jsonPath("$.permissions[0]").value("overview"));

        assertThat(roles.findById("campus-team")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT custom_role_id FROM users WHERE id = ?", String.class, staff.getId()))
                .isEqualTo("campus-crew");
        assertThat(permissions("campus-crew")).containsExactly("overview");

        // Without a name only the id changes; the same id only changes the name.
        call(post("/internal/roles/campus-crew/rename"), "{\"new_id\":\"crew\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("crew"))
                .andExpect(jsonPath("$.name").value("Campus Crew"));
        call(post("/internal/roles/crew/rename"), "{\"new_id\":\"crew\",\"name\":\"Crew\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("crew"))
                .andExpect(jsonPath("$.name").value("Crew"));
    }

    @Test
    void renameErrors() throws Exception {
        roles.saveAndFlush(new Role("one", "One", Set.of(), null));
        roles.saveAndFlush(new Role("two", "Two", Set.of(), null));
        call(post("/internal/roles/missing/rename"), "{\"new_id\":\"other\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("ROLE_NOT_FOUND"));
        call(post("/internal/roles/one/rename"), "{\"new_id\":\"two\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("ROLE_EXISTS"));
        call(post("/internal/roles/one/rename"), "{\"new_id\":\"super_admin\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("ROLE_RESERVED"));
        call(post("/internal/roles/admin/rename"), "{\"new_id\":\"admins\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("ROLE_BUILTIN"));
        assertThat(roles.findById("one")).isPresent();
    }

    @Test
    void deleteRole() throws Exception {
        roles.saveAndFlush(new Role("free", "Free", Set.of("overview"), null));
        roles.saveAndFlush(new Role("busy", "Busy", Set.of("overview"), null));
        staffOn("busy", "busy-staff@example.com");

        call(delete("/internal/roles/free"), null).andExpect(status().isNoContent());
        assertThat(roles.findById("free")).isEmpty();
        assertThat(permissions("free")).isEmpty();

        call(delete("/internal/roles/busy"), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("ROLE_IN_USE"));
        call(delete("/internal/roles/admin"), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("ROLE_BUILTIN"));
        call(delete("/internal/roles/missing"), null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("ROLE_NOT_FOUND"));
    }

    @Test
    void syncSavesTheGoodRolesAndReportsTheRest() throws Exception {
        roles.saveAndFlush(new Role("campus-team", "Old Name", Set.of("overview"), null));
        roles.saveAndFlush(new Role("untouched", "Untouched", Set.of("overview"), null));

        call(post("/internal/roles/sync"), """
                {"roles":[
                  {"id":"campus-team","name":"Campus Team","permissions":["student_management"]},
                  {"id":"reviewers","name":"Reviewers","permissions":["overview","analysis"]},
                  {"id":"admin","name":"Admin","permissions":["overview"]},
                  {"id":"super_admin","name":"Super Admin","permissions":[]},
                  {"id":"bad-perms","name":"Bad","permissions":["overview","launch_rockets"]},
                  {"id":"no-name","permissions":[]},
                  {"name":"No Id","permissions":[]}
                ]}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(7))
                .andExpect(jsonPath("$.created").value(1))
                .andExpect(jsonPath("$.updated").value(1))
                .andExpect(jsonPath("$.skipped").value(5))
                .andExpect(jsonPath("$.problems.length()").value(5))
                .andExpect(jsonPath("$.problems[0].id").value("admin"))
                .andExpect(jsonPath("$.problems[0].result").value("skipped"))
                .andExpect(jsonPath("$.problems[0].reason").value("ROLE_BUILTIN: Built-in roles cannot be changed"))
                .andExpect(jsonPath("$.problems[1].reason").value("ROLE_RESERVED: This role id is reserved"))
                .andExpect(jsonPath("$.problems[2].id").value("bad-perms"))
                .andExpect(jsonPath("$.problems[2].reason").value("UNKNOWN_PERMISSION: Unknown permission: launch_rockets"))
                .andExpect(jsonPath("$.problems[3].id").value("no-name"))
                .andExpect(jsonPath("$.problems[4].id").doesNotExist());

        assertThat(roles.findById("campus-team").orElseThrow().getName()).isEqualTo("Campus Team");
        assertThat(permissions("campus-team")).containsExactly("student_management");
        assertThat(permissions("reviewers")).containsExactly("analysis", "overview");
        assertThat(roles.findById("bad-perms")).isEmpty();
        assertThat(roles.findById("untouched")).isPresent();
        assertThat(permissions("admin")).hasSize(12);
    }

    @Test
    void syncLimits() throws Exception {
        call(post("/internal/roles/sync"), "{}")
                .andExpect(status().isUnprocessableContent());
        String many = "{\"roles\":[" + String.join(",",
                java.util.Collections.nCopies(501, "{\"id\":\"r\",\"name\":\"R\",\"permissions\":[]}")) + "]}";
        call(post("/internal/roles/sync"), many).andExpect(status().isUnprocessableContent());
    }
}
