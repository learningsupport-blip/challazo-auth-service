package com.challazo.auth.admin;

import static com.challazo.auth.TestAccounts.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.security.Permissions;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** /admin/access: permissions, roles and staff users (Super Admin only). */
@IntegrationTest
class AccessTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JwtDecoder jwtDecoder;

    TestAccounts accounts;
    String root;

    @BeforeEach
    void setUp() throws Exception {
        accounts = new TestAccounts(mvc, users, passwordEncoder);
        accounts.create("root@example.com", UserRole.SUPER_ADMIN);
        root = accounts.token("root@example.com");
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions json(MockHttpServletRequestBuilder request, String body) throws Exception {
        return as(root, request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void onlySuperAdmin() throws Exception {
        accounts.create("admin@example.com", UserRole.ADMIN);
        as(accounts.token("admin@example.com"), get("/admin/access/roles"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("SUPER_ADMIN_REQUIRED"));
        mvc.perform(get("/admin/access/roles")).andExpect(status().isUnauthorized());
    }

    @Test
    void superAdminTokenHasEveryPermission() throws Exception {
        assertThat(jwtDecoder.decode(root).getClaimAsStringList("permissions"))
                .containsExactlyElementsOf(Permissions.ALL);
    }

    @Test
    void permissionsList() throws Exception {
        as(root, get("/admin/access/permissions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(12))
                .andExpect(jsonPath("$[0].key").value("overview"))
                .andExpect(jsonPath("$[0].label").value("Overview"))
                .andExpect(jsonPath("$[0].group").value("Administration"))
                .andExpect(jsonPath("$[11].key").value("product_management"));
    }

    @Test
    void roleLifecycle() throws Exception {
        as(root, get("/admin/access/roles"))
                .andExpect(jsonPath("$[0].id").value("admin"))
                .andExpect(jsonPath("$[0].built_in").value(true))
                .andExpect(jsonPath("$[0].assignable").value(true))
                .andExpect(jsonPath("$[0].permissions.length()").value(12))
                .andExpect(jsonPath("$[1].id").value("student"))
                .andExpect(jsonPath("$[1].assignable").value(false))
                .andExpect(jsonPath("$[1].summary").value("Student portal"));

        json(post("/admin/access/roles"), "{\"name\":\" Campus Lead! \",\"permissions\":[\"student_management\",\"overview\",\"overview\",\" \"]}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value("campus-lead"))
                .andExpect(jsonPath("$.key").value("campus-lead"))
                .andExpect(jsonPath("$.name").value("Campus Lead!"))
                .andExpect(jsonPath("$.built_in").value(false))
                .andExpect(jsonPath("$.permissions[0]").value("overview"))
                .andExpect(jsonPath("$.permissions[1]").value("student_management"))
                .andExpect(jsonPath("$.created_at").isNotEmpty());

        json(post("/admin/access/roles"), "{\"name\":\"campus lead\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("ROLE_EXISTS"))
                .andExpect(jsonPath("$.detail.message").value("A role with this name already exists"));
        json(post("/admin/access/roles"), "{\"name\":\"Admin\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("ROLE_RESERVED"))
                .andExpect(jsonPath("$.detail.message").value("This role name is reserved"));
        json(post("/admin/access/roles"), "{\"name\":\"X\",\"permissions\":[\"role_management\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("UNKNOWN_PERMISSION"))
                .andExpect(jsonPath("$.detail.message").value("Unknown permission: role_management"));
        json(post("/admin/access/roles"), "{\"name\":\"\"}").andExpect(status().isUnprocessableContent());

        // A user on the role, then rename: the id changes and the user follows.
        String userBody = json(post("/admin/access/users"), """
                {"first_name":"Lead","last_name":"One","email":"Lead@Example.com","password":"Passw0rd1","role_id":"campus-lead"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("custom"))
                .andExpect(jsonPath("$.custom_role_id").value("campus-lead"))
                .andExpect(jsonPath("$.custom_role_name").value("Campus Lead!"))
                .andExpect(jsonPath("$.email").value("lead@example.com"))
                .andReturn().getResponse().getContentAsString();
        String userId = JsonPath.read(userBody, "$.id");

        json(patch("/admin/access/roles/campus-lead"), "{\"name\":\"Campus Head\",\"permissions\":[\"overview\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("campus-head"))
                .andExpect(jsonPath("$.permissions.length()").value(1));
        User user = users.findById(UUID.fromString(userId)).orElseThrow();
        assertThat(user.getCustomRoleId()).isEqualTo("campus-head");
        json(patch("/admin/access/roles/campus-head"), "{\"permissions\":[\"overview\",\"analysis\"]}")
                .andExpect(jsonPath("$.permissions.length()").value(2));
        json(patch("/admin/access/roles/admin"), "{\"name\":\"Boss\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("ROLE_BUILTIN"))
                .andExpect(jsonPath("$.detail.message").value("The Admin role cannot be changed"));
        json(patch("/admin/access/roles/nope"), "{\"name\":\"Boss\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("ROLE_NOT_FOUND"));

        as(root, delete("/admin/access/roles/campus-head"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("ROLE_IN_USE"))
                .andExpect(jsonPath("$.detail.message").value("Remove this role from its users before deleting it"));
        as(root, delete("/admin/access/users/" + userId)).andExpect(status().isOk());
        as(root, delete("/admin/access/roles/campus-head"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Role deleted successfully"));
        as(root, delete("/admin/access/roles/campus-head"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.message").value("Role not found"));
        as(root, delete("/admin/access/roles/admin"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.message").value("The Admin role cannot be deleted"));
    }

    @Test
    void customRoleGetsOnlyItsPermissions() throws Exception {
        json(post("/admin/access/roles"), "{\"name\":\"Viewer\",\"permissions\":[\"overview\"]}").andExpect(status().isCreated());
        json(post("/admin/access/users"), """
                {"first_name":"V","last_name":"One","email":"viewer@example.com","password":"Passw0rd!","role_id":"viewer"}""")
                .andExpect(status().isCreated());
        // New staff must finish their profile first.
        String token = accounts.token("viewer@example.com");
        assertThat(jwtDecoder.decode(token).getClaimAsStringList("permissions")).containsExactly("overview");
        assertThat(jwtDecoder.decode(token).getClaimAsBoolean("profile_completed")).isFalse();
        User viewer = users.findByEmail("viewer@example.com").orElseThrow();
        viewer.setProfileCompleted(true);
        users.saveAndFlush(viewer);
        String ready = accounts.token("viewer@example.com");
        as(ready, get("/admin/overview")).andExpect(status().isOk());
        as(ready, get("/admin/users/export")).andExpect(status().isForbidden());
        as(ready, get("/auth/me"))
                .andExpect(jsonPath("$.custom_role_name").value("Viewer"))
                .andExpect(jsonPath("$.permissions[0]").value("overview"));
    }

    @Test
    void staffUsers() throws Exception {
        accounts.create("student@example.com", UserRole.STUDENT);
        String body = json(post("/admin/access/users"), """
                {"first_name":"Asha","last_name":"Admin","email":"asha@example.com","password":"Passw0rd1","role_id":"admin"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("admin"))
                .andExpect(jsonPath("$.custom_role_id").doesNotExist())
                .andExpect(jsonPath("$.name").value("Asha Admin"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");
        User created = users.findById(UUID.fromString(id)).orElseThrow();
        assertThat(created.isProfileCompleted()).isFalse();
        assertThat(created.isEmailVerified()).isFalse();

        json(post("/admin/access/users"), """
                {"first_name":"A","last_name":"B","email":"asha@example.com","password":"Passw0rd1","role_id":"admin"}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_TAKEN"))
                .andExpect(jsonPath("$.detail.message").value("Email is already registered"));
        json(post("/admin/access/users"), """
                {"first_name":"A","last_name":"B","email":"b@example.com","password":"Passw0rd1","role_id":"student"}""")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("ROLE_NOT_FOUND"));
        json(post("/admin/access/users"), """
                {"first_name":"A","last_name":"B","email":"b@example.com","password":"short","role_id":"admin"}""")
                .andExpect(status().isUnprocessableContent());

        as(root, get("/admin/access/users"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].email").value("asha@example.com"))
                .andExpect(jsonPath("$[1].role").value("super_admin"));

        json(patch("/admin/access/users/" + id), "{\"first_name\":\"Asha\",\"last_name\":\"K\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("ROLE_ID_REQUIRED"))
                .andExpect(jsonPath("$.detail.message").value("role_id is required"));
        json(patch("/admin/access/users/" + id), "{\"first_name\":\"Asha\",\"last_name\":\"K\",\"role_id\":\"admin\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Asha K"));
        String rootId = users.findByEmail("root@example.com").orElseThrow().getId().toString();
        json(patch("/admin/access/users/" + rootId), "{\"first_name\":\"Root\",\"last_name\":\"User\",\"role_id\":\"admin\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("SUPER_ADMIN_ROLE_LOCKED"))
                .andExpect(jsonPath("$.detail.message").value("A Super Admin role cannot be changed"));
        json(patch("/admin/access/users/" + rootId), "{\"first_name\":\"Root\",\"last_name\":\"User\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("super_admin"));
        String studentId = users.findByEmail("student@example.com").orElseThrow().getId().toString();
        json(patch("/admin/access/users/" + studentId), "{\"first_name\":\"S\",\"last_name\":\"T\",\"role_id\":\"admin\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("USER_NOT_FOUND"));

        as(root, delete("/admin/access/users/" + rootId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("SUPER_ADMIN_DELETE_LOCKED"))
                .andExpect(jsonPath("$.detail.message").value("A Super Admin account cannot be deleted"));
        as(root, delete("/admin/access/users/" + studentId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.message").value("User not found"));
        as(root, delete("/admin/access/users/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("User deleted successfully"));
    }
}
