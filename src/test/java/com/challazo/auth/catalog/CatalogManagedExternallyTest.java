package com.challazo.auth.catalog;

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
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.TestAccounts;
import com.challazo.auth.internal.InternalSecretCheck;
import com.challazo.auth.product.ProductRepository;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** CATALOG_MANAGED_EXTERNALLY=true: admin catalog writes are refused, reads and the sync still work. */
@IntegrationTest
@TestPropertySource(properties = "CATALOG_MANAGED_EXTERNALLY=true")
class CatalogManagedExternallyTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    UserRepository users;

    @Autowired
    ProductRepository products;

    @Autowired
    PasswordEncoder passwordEncoder;

    String token;
    UUID campus;
    UUID batch;
    UUID product;

    @BeforeEach
    void setUp() throws Exception {
        TestAccounts accounts = new TestAccounts(mvc, users, passwordEncoder);
        accounts.create("root@example.com", UserRole.SUPER_ADMIN);
        token = accounts.token("root@example.com");
        campus = jdbc.queryForObject(
                "INSERT INTO universities (name, location) VALUES ('NIAT Hyderabad', 'Hyderabad') RETURNING id", UUID.class);
        batch = jdbc.queryForObject(
                "INSERT INTO batches (university_id, name, total_students) VALUES (?, '2026', 60) RETURNING id",
                UUID.class, campus);
        product = products.findByNameIgnoreCase("NxtWave Academy").orElseThrow().getId();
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
                .andExpect(jsonPath("$.detail.code").value("CATALOG_MANAGED_EXTERNALLY"))
                .andExpect(jsonPath("$.detail.message").value(
                        "Products, universities and batches are managed in Challazo. Make this change there."));
    }

    @Test
    void adminWritesAreRefused() throws Exception {
        refused(admin(post("/products"), "{\"name\":\"New\",\"category\":\"NON_NIAT\"}"));
        refused(admin(patch("/products/" + product), "{\"name\":\"Renamed\"}"));
        refused(admin(delete("/products/" + product), null));

        refused(admin(post("/universities"), "{\"name\":\"NIAT Pune\",\"location\":\"Pune\"}"));
        refused(admin(patch("/universities/" + campus), "{\"name\":\"Renamed\"}"));
        refused(admin(delete("/universities/" + campus), null));

        refused(admin(post("/universities/" + campus + "/batches"), "{\"name\":\"2027\",\"total_students\":60}"));
        refused(admin(patch("/universities/" + campus + "/batches/" + batch), "{\"name\":\"2028\"}"));
        refused(admin(delete("/universities/" + campus + "/batches/" + batch), null));

        assertThat(products.findById(product).orElseThrow().getName()).isEqualTo("NxtWave Academy");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM universities", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM batches", Integer.class)).isOne();
    }

    @Test
    void readsStillWork() throws Exception {
        mvc.perform(get("/products")).andExpect(status().isOk());
        admin(get("/products/admin"), null).andExpect(status().isOk());
        mvc.perform(get("/universities")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/universities/" + campus)).andExpect(status().isOk());
        mvc.perform(get("/universities/" + campus + "/batches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void theSyncStillWorks() throws Exception {
        mvc.perform(put("/internal/catalog/products/4a1b2c3d4e5f40718293a4b5c6d7e8f9")
                        .header(InternalSecretCheck.HEADER, "test-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"NxtWave Pro\",\"category\":\"NON_NIAT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("NxtWave Pro"));
    }

    @Test
    void cloudBuildTurnsItOn() throws Exception {
        String cloudbuild = Files.readString(Path.of("cloudbuild.yaml"));
        assertThat(cloudbuild).contains("_CATALOG_MANAGED_EXTERNALLY: 'true'")
                .contains("CATALOG_MANAGED_EXTERNALLY=${_CATALOG_MANAGED_EXTERNALLY}");
    }
}
