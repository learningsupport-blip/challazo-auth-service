package com.challazo.auth.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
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
import com.challazo.auth.campus.BatchRepository;
import com.challazo.auth.campus.UniversityRepository;
import com.challazo.auth.catalog.CatalogIds;
import com.challazo.auth.product.ProductRepository;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** /internal/catalog: Challazo's products, universities and batches, kept with Challazo's IDs. */
@IntegrationTest
class InternalCatalogTest {

    static final String SECRET = "test-internal-secret";

    // Challazo IDs: 32 hex characters, no hyphens.
    static final String P_NIAT = "0a1b2c3d4e5f40718293a4b5c6d7e8f9";
    static final String P_ACADEMY = "1a1b2c3d4e5f40718293a4b5c6d7e8f9";
    static final String P_LAUNCHPAD = "2a1b2c3d4e5f40718293a4b5c6d7e8f9";
    static final String P_GENERAL = "3a1b2c3d4e5f40718293a4b5c6d7e8f9";
    static final String P_NEW = "4a1b2c3d4e5f40718293a4b5c6d7e8f9";
    static final String U_HYD = "5a1b2c3d4e5f40718293a4b5c6d7e8f9";
    static final String U_PUNE = "6a1b2c3d4e5f40718293a4b5c6d7e8f9";
    static final String B_HYD_2026 = "7a1b2c3d4e5f40718293a4b5c6d7e8f9";
    static final String B_HYD_2027 = "8a1b2c3d4e5f40718293a4b5c6d7e8f9";
    static final String B_PUNE_2026 = "9a1b2c3d4e5f40718293a4b5c6d7e8f9";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    UserRepository users;

    @Autowired
    ProductRepository products;

    @Autowired
    UniversityRepository universities;

    @Autowired
    BatchRepository batches;

    @Autowired
    PasswordEncoder passwordEncoder;

    TestAccounts accounts;

    @BeforeEach
    void setUp() {
        accounts = new TestAccounts(mvc, users, passwordEncoder);
    }

    static UUID uuid(String hex) {
        return CatalogIds.parse(hex, "id");
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header(InternalSecretCheck.HEADER, SECRET);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    private ResultActions putProduct(String id, String name, String category) throws Exception {
        return send(put("/internal/catalog/products/" + id),
                "{\"name\":\"%s\",\"category\":\"%s\"}".formatted(name, category));
    }

    private ResultActions putUniversity(String id, String name, String location) throws Exception {
        return send(put("/internal/catalog/universities/" + id),
                "{\"name\":\"%s\",\"location\":\"%s\",\"college_type\":\"NIAT\"}".formatted(name, location));
    }

    private ResultActions putBatch(String id, String universityId, String name) throws Exception {
        return send(put("/internal/catalog/batches/" + id),
                "{\"university_id\":\"%s\",\"name\":\"%s\",\"total_students\":60}".formatted(universityId, name));
    }

    /** A student on this product (and campus and batch, when given). */
    private User student(String email, UUID productId, UUID universityId, UUID batchId) {
        User user = accounts.create(email, UserRole.STUDENT);
        user.setProduct(products.findById(productId).orElseThrow());
        if (universityId != null) {
            user.setUniversity(universities.findById(universityId).orElseThrow());
        }
        if (batchId != null) {
            user.setBatch(batches.findById(batchId).orElseThrow());
        }
        return users.saveAndFlush(user);
    }

    private UUID seededProductId(String name) {
        return products.findByNameIgnoreCase(name).orElseThrow().getId();
    }

    // ----- products --------------------------------------------------------

    @Test
    void putProductCreatesAndUpdatesWithChallazosId() throws Exception {
        // A Firestore document almost as it is: unknown fields are ignored.
        send(put("/internal/catalog/products/" + P_NEW), """
                {"id":"%s","name":"NxtWave Pro","category":"non_niat","associate_all_niat_campuses":true,
                 "profile_verification_enabled":true,"is_active":true,"created_by":"abc",
                 "created_at":"2026-12-01T10:00:00+05:30","updated_at":"2026-12-01T10:00:00+05:30"}"""
                .formatted(P_NEW))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(uuid(P_NEW).toString()))
                .andExpect(jsonPath("$.name").value("NxtWave Pro"))
                .andExpect(jsonPath("$.category").value("NON_NIAT"))
                // Allowed only on NIAT products.
                .andExpect(jsonPath("$.associate_all_niat_campuses").value(false))
                .andExpect(jsonPath("$.profile_verification_enabled").value(true))
                .andExpect(jsonPath("$.is_active").value(true));
        mvc.perform(get("/products"))
                .andExpect(jsonPath("$[?(@.id == '%s')].name".formatted(uuid(P_NEW))).value("NxtWave Pro"));

        // The hyphenated form is the same ID: this updates it.
        send(put("/internal/catalog/products/" + uuid(P_NEW)),
                "{\"name\":\"NxtWave Pro 2\",\"category\":\"NON_NIAT\",\"is_active\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("NxtWave Pro 2"))
                .andExpect(jsonPath("$.profile_verification_enabled").value(false))
                .andExpect(jsonPath("$.is_active").value(false));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM products WHERE id = ?", Integer.class, uuid(P_NEW)))
                .isOne();
    }

    @Test
    void putProductChecksItsInput() throws Exception {
        putProduct("not-an-id", "X", "NIAT")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("id: ID must be a 32-character hex ID or a UUID"));
        send(put("/internal/catalog/products/" + P_NEW),
                "{\"id\":\"%s\",\"name\":\"X\",\"category\":\"NIAT\"}".formatted(P_ACADEMY))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("id: The id in the body does not match the id in the URL"));
        putProduct(P_NEW, "X", "OTHER")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("category: Category must be NIAT, NON_NIAT or GENERAL"));
        send(put("/internal/catalog/products/" + P_NEW), "{\"category\":\"NIAT\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("name: Name is required"));
    }

    @Test
    void seededProductWithTheSameNameTakesChallazosId() throws Exception {
        UUID seeded = seededProductId("NIAT");
        putProduct(P_NIAT, "niat", "NIAT")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(uuid(P_NIAT).toString()));
        assertThat(products.findById(seeded)).isEmpty();
        assertThat(jdbc.queryForList("SELECT id FROM products WHERE lower(name) = 'niat'", UUID.class))
                .containsExactly(uuid(P_NIAT));
    }

    @Test
    void usersOfASeededProductMoveToChallazosProduct() throws Exception {
        UUID seeded = seededProductId("NxtWave Academy");
        User one = student("academy1@example.com", seeded, null, null);
        User two = student("academy2@example.com", seeded, null, null);
        putProduct(P_ACADEMY, "NxtWave Academy", "NON_NIAT")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(uuid(P_ACADEMY).toString()));
        assertThat(products.findById(seeded)).isEmpty();
        assertThat(jdbc.queryForList("SELECT product_id FROM users WHERE id IN (?, ?)", UUID.class,
                one.getId(), two.getId())).containsOnly(uuid(P_ACADEMY));
        // The moved user's details now show Challazo's product.
        mvc.perform(get("/internal/users/" + one.getId()).header(InternalSecretCheck.HEADER, SECRET))
                .andExpect(jsonPath("$.product_id").value(uuid(P_ACADEMY).toString()))
                .andExpect(jsonPath("$.product_name").value("NxtWave Academy"))
                .andExpect(jsonPath("$.product_category").value("NON_NIAT"));
    }

    @Test
    void sameNameInUseOnAProductThatIsNotSeededIsAClearError() throws Exception {
        UUID local = jdbc.queryForObject(
                "INSERT INTO products (name, category) VALUES ('NxtWave Pro', 'NON_NIAT') RETURNING id", UUID.class);
        student("pro@example.com", local, null, null);
        putProduct(P_NEW, "NxtWave Pro", "NON_NIAT")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("CATALOG_ID_CONFLICT"))
                .andExpect(jsonPath("$.detail.message").value(
                        "Product with name \"NxtWave Pro\" already exists here with ID " + CatalogIds.hex(local)
                                + ", and 1 user uses it, so it cannot be replaced by Challazo's ID " + P_NEW
                                + ". Rename one of them, or move those users first."));
    }

    @Test
    void seededProductUsersDoNotMoveToAnotherCategory() throws Exception {
        student("niat@example.com", seededProductId("NIAT"), null, null);
        putProduct(P_NIAT, "NIAT", "NON_NIAT")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("CATALOG_ID_CONFLICT"))
                .andExpect(jsonPath("$.detail.message").value(
                        "Product \"NIAT\" here is NIAT but Challazo's (" + P_NIAT
                                + ") is NON_NIAT, so its users cannot be moved to it. Make the categories match in Challazo."));
    }

    @Test
    void deleteProductDeletesOrDeactivates() throws Exception {
        putProduct(P_NEW, "Unused", "NON_NIAT").andExpect(status().isOk());
        send(delete("/internal/catalog/products/" + P_NEW), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(uuid(P_NEW).toString()))
                .andExpect(jsonPath("$.result").value("deleted"));
        assertThat(products.findById(uuid(P_NEW))).isEmpty();

        putProduct(P_ACADEMY, "Used", "NON_NIAT").andExpect(status().isOk());
        student("used@example.com", uuid(P_ACADEMY), null, null);
        send(delete("/internal/catalog/products/" + P_ACADEMY), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("deactivated"));
        assertThat(products.findById(uuid(P_ACADEMY)).orElseThrow().isActive()).isFalse();

        send(delete("/internal/catalog/products/" + P_NEW), null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("PRODUCT_NOT_FOUND"));
    }

    // ----- universities and batches ----------------------------------------

    @Test
    void putUniversityCreatesAndUpdates() throws Exception {
        send(put("/internal/catalog/universities/" + U_HYD), """
                {"name":"NIAT Hyderabad","location":"Hyderabad","college_type":"NIAT","total_students":500,
                 "display_label":"NIAT Hyderabad, Hyderabad","created_by":"x","created_at":"2026-12-01"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(uuid(U_HYD).toString()))
                .andExpect(jsonPath("$.college_type").value("NIAT"))
                .andExpect(jsonPath("$.total_students").value(500))
                .andExpect(jsonPath("$.is_active").value(true));
        // Non NIAT drops the headcount, the same as challazo-backend.
        send(put("/internal/catalog/universities/" + U_HYD),
                "{\"name\":\"Other College\",\"location\":\"Hyderabad\",\"college_type\":\"Non NIAT\",\"total_students\":500}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Other College"))
                .andExpect(jsonPath("$.college_type").value("Non NIAT"))
                .andExpect(jsonPath("$.total_students").doesNotExist());
        mvc.perform(get("/universities/" + uuid(U_HYD))).andExpect(jsonPath("$.name").value("Other College"));
    }

    @Test
    void putBatchNeedsItsUniversity() throws Exception {
        putBatch(B_HYD_2026, U_HYD, "2026")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("UNKNOWN_UNIVERSITY"));
        putUniversity(U_HYD, "NIAT Hyderabad", "Hyderabad").andExpect(status().isOk());
        putBatch(B_HYD_2026, U_HYD, "2026")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(uuid(B_HYD_2026).toString()))
                .andExpect(jsonPath("$.university_id").value(uuid(U_HYD).toString()))
                .andExpect(jsonPath("$.university_name").value("NIAT Hyderabad"))
                .andExpect(jsonPath("$.total_students").value(60));
        // A missing headcount is unset, as Challazo reads it.
        send(put("/internal/catalog/batches/" + B_HYD_2026),
                "{\"university_id\":\"%s\",\"name\":\"2026-30\"}".formatted(U_HYD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("2026-30"))
                .andExpect(jsonPath("$.total_students").doesNotExist());
    }

    @Test
    void batchMovesOnlyWhileUnused() throws Exception {
        putUniversity(U_HYD, "NIAT Hyderabad", "Hyderabad").andExpect(status().isOk());
        putUniversity(U_PUNE, "NIAT Pune", "Pune").andExpect(status().isOk());
        putBatch(B_HYD_2026, U_HYD, "2026").andExpect(status().isOk());
        putBatch(B_HYD_2026, U_PUNE, "2026")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.university_id").value(uuid(U_PUNE).toString()));

        student("pune@example.com", seededProductId("NIAT"), uuid(U_PUNE), uuid(B_HYD_2026));
        putBatch(B_HYD_2026, U_HYD, "2026")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("BATCH_HAS_USERS"));
    }

    @Test
    void localBatchWithTheSameNameIsReplaced() throws Exception {
        putUniversity(U_HYD, "NIAT Hyderabad", "Hyderabad").andExpect(status().isOk());
        UUID local = jdbc.queryForObject(
                "INSERT INTO batches (university_id, name, total_students) VALUES (?, '2026', 60) RETURNING id",
                UUID.class, uuid(U_HYD));
        putBatch(B_HYD_2026, U_HYD, "2026").andExpect(status().isOk());
        assertThat(batches.findById(local)).isEmpty();
    }

    @Test
    void deleteUniversityAndBatchDeleteOrDeactivate() throws Exception {
        putUniversity(U_HYD, "NIAT Hyderabad", "Hyderabad").andExpect(status().isOk());
        putBatch(B_HYD_2026, U_HYD, "2026").andExpect(status().isOk());
        putBatch(B_HYD_2027, U_HYD, "2027").andExpect(status().isOk());
        putUniversity(U_PUNE, "NIAT Pune", "Pune").andExpect(status().isOk());
        putBatch(B_PUNE_2026, U_PUNE, "2026").andExpect(status().isOk());
        student("hyd@example.com", seededProductId("NIAT"), uuid(U_HYD), uuid(B_HYD_2026));

        // Used batch: inactive, and gone from the sign-up list.
        send(delete("/internal/catalog/batches/" + B_HYD_2026), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("deactivated"));
        send(delete("/internal/catalog/batches/" + B_HYD_2027), null)
                .andExpect(jsonPath("$.result").value("deleted"));
        mvc.perform(get("/universities/" + uuid(U_HYD) + "/batches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Used university: inactive and hidden. Unused: deleted with its batches.
        send(delete("/internal/catalog/universities/" + U_HYD), null)
                .andExpect(jsonPath("$.result").value("deactivated"));
        send(delete("/internal/catalog/universities/" + U_PUNE), null)
                .andExpect(jsonPath("$.result").value("deleted"));
        assertThat(batches.findById(uuid(B_PUNE_2026))).isEmpty();
        mvc.perform(get("/universities"))
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/universities/" + uuid(U_HYD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_active").value(false));

        send(delete("/internal/catalog/universities/" + U_PUNE), null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("UNKNOWN_UNIVERSITY"));
        send(delete("/internal/catalog/batches/" + B_PUNE_2026), null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("UNKNOWN_BATCH"));
    }

    // ----- full sync -------------------------------------------------------

    private static String syncBody(List<String> products, List<String> universities, List<String> batches) {
        return "{\"products\":[" + String.join(",", products) + "],\"universities\":["
                + String.join(",", universities) + "],\"batches\":[" + String.join(",", batches) + "]}";
    }

    private static String product(String id, String name, String category) {
        return "{\"id\":\"%s\",\"name\":\"%s\",\"category\":\"%s\",\"is_active\":true}".formatted(id, name, category);
    }

    private static String university(String id, String name, String location) {
        return "{\"id\":\"%s\",\"name\":\"%s\",\"location\":\"%s\"}".formatted(id, name, location);
    }

    private static String batch(String id, String universityId, String name) {
        return "{\"id\":\"%s\",\"university_id\":\"%s\",\"name\":\"%s\",\"total_students\":40}"
                .formatted(id, universityId, name);
    }

    private static List<String> challazoProducts() {
        return List.of(
                product(P_NIAT, "NIAT", "NIAT"),
                product(P_ACADEMY, "NxtWave Academy", "NON_NIAT"),
                product(P_LAUNCHPAD, "NxtWave Launchpad", "NON_NIAT"),
                product(P_GENERAL, "General", "GENERAL"));
    }

    @Test
    void fullSyncMovesUsersOfEverySeededProduct() throws Exception {
        User niat = student("niat@example.com", seededProductId("NIAT"), null, null);
        User launchpad = student("launchpad@example.com", seededProductId("NxtWave Launchpad"), null, null);
        User general = student("general@example.com", seededProductId("General"), null, null);
        send(post("/internal/catalog/sync"), syncBody(challazoProducts(), List.of(), List.of()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.created").value(4))
                .andExpect(jsonPath("$.products.replaced").value(4))
                .andExpect(jsonPath("$.products.users_moved").value(3))
                .andExpect(jsonPath("$.products.deleted").value(0))
                .andExpect(jsonPath("$.universities.users_moved").value(0));
        assertThat(jdbc.queryForList("SELECT id FROM products", UUID.class))
                .containsExactlyInAnyOrder(uuid(P_NIAT), uuid(P_ACADEMY), uuid(P_LAUNCHPAD), uuid(P_GENERAL));
        assertThat(productOf(niat)).isEqualTo(uuid(P_NIAT));
        assertThat(productOf(launchpad)).isEqualTo(uuid(P_LAUNCHPAD));
        assertThat(productOf(general)).isEqualTo(uuid(P_GENERAL));
    }

    @Test
    void generalUnderAnotherNameInChallazoIsStillAClearError() throws Exception {
        student("general@example.com", seededProductId("General"), null, null);
        // No Challazo product is called "General", so its users have nowhere to go.
        send(post("/internal/catalog/sync"), syncBody(List.of(product(P_GENERAL, "Others", "GENERAL")),
                List.of(), List.of()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("CATALOG_ID_CONFLICT"))
                .andExpect(jsonPath("$.detail.message").value(
                        containsString("Product with category GENERAL (\"General\") already exists here")));
    }

    private UUID productOf(User user) {
        return jdbc.queryForObject("SELECT product_id FROM users WHERE id = ?", UUID.class, user.getId());
    }

    @Test
    void fullSync() throws Exception {
        UUID unusedCampus = jdbc.queryForObject(
                "INSERT INTO universities (name, location) VALUES ('Old Campus', 'Delhi') RETURNING id", UUID.class);
        UUID usedCampus = jdbc.queryForObject(
                "INSERT INTO universities (name, location) VALUES ('Used Campus', 'Delhi') RETURNING id", UUID.class);
        UUID usedBatch = jdbc.queryForObject(
                "INSERT INTO batches (university_id, name, total_students) VALUES (?, '2025', 30) RETURNING id",
                UUID.class, usedCampus);
        UUID unusedBatch = jdbc.queryForObject(
                "INSERT INTO batches (university_id, name, total_students) VALUES (?, '2024', 30) RETURNING id",
                UUID.class, usedCampus);
        // A product Challazo doesn't have, used by a student: kept, but inactive.
        UUID localProduct = jdbc.queryForObject(
                "INSERT INTO products (name, category) VALUES ('Local Only', 'NON_NIAT') RETURNING id", UUID.class);
        User user = student("old@example.com", localProduct, usedCampus, usedBatch);

        List<String> productList = new ArrayList<>(challazoProducts());
        productList.add(product(P_NEW, "NxtWave Pro", "NON_NIAT"));
        String body = syncBody(productList,
                List.of(university(U_HYD, "NIAT Hyderabad", "Hyderabad"), university(U_PUNE, "NIAT Pune", "Pune")),
                List.of(batch(B_HYD_2026, U_HYD, "2026"), batch(B_HYD_2027, U_HYD, "2027"),
                        batch(B_PUNE_2026, U_PUNE, "2026")));
        send(post("/internal/catalog/sync"), body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.created").value(5))
                .andExpect(jsonPath("$.products.replaced").value(4))
                .andExpect(jsonPath("$.products.deactivated").value(1))
                .andExpect(jsonPath("$.products.deleted").value(0))
                .andExpect(jsonPath("$.universities.created").value(2))
                .andExpect(jsonPath("$.universities.deleted").value(1))
                .andExpect(jsonPath("$.universities.deactivated").value(1))
                .andExpect(jsonPath("$.batches.created").value(3))
                .andExpect(jsonPath("$.batches.deleted").value(1))
                .andExpect(jsonPath("$.batches.deactivated").value(1));

        assertThat(jdbc.queryForList("SELECT id FROM products WHERE is_active ORDER BY name", UUID.class))
                .containsExactly(uuid(P_GENERAL), uuid(P_NIAT), uuid(P_ACADEMY), uuid(P_LAUNCHPAD), uuid(P_NEW));
        assertThat(products.findById(localProduct).orElseThrow().isActive()).isFalse();
        assertThat(universities.findById(unusedCampus)).isEmpty();
        assertThat(universities.findById(usedCampus).orElseThrow().isActive()).isFalse();
        assertThat(batches.findById(unusedBatch)).isEmpty();
        assertThat(batches.findById(usedBatch).orElseThrow().isActive()).isFalse();
        // The student keeps everything they had.
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT product_id, university_id, batch_id FROM users WHERE id = ?", user.getId());
        assertThat(row).containsEntry("product_id", localProduct)
                .containsEntry("university_id", usedCampus).containsEntry("batch_id", usedBatch);
        mvc.perform(get("/universities")).andExpect(jsonPath("$.length()").value(2));

        // Second run: Challazo dropped NxtWave Pro and the Pune 2026 batch.
        String second = syncBody(challazoProducts(),
                List.of(university(U_HYD, "NIAT Hyderabad", "Hyderabad"), university(U_PUNE, "NIAT Pune", "Pune")),
                List.of(batch(B_HYD_2026, U_HYD, "2026"), batch(B_HYD_2027, U_HYD, "2027")));
        send(post("/internal/catalog/sync"), second)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.created").value(0))
                .andExpect(jsonPath("$.products.updated").value(4))
                .andExpect(jsonPath("$.products.replaced").value(0))
                .andExpect(jsonPath("$.products.deleted").value(1))
                // Local Only is still used and already inactive: not counted again.
                .andExpect(jsonPath("$.products.deactivated").value(0))
                .andExpect(jsonPath("$.universities.updated").value(2))
                .andExpect(jsonPath("$.universities.deactivated").value(0))
                .andExpect(jsonPath("$.batches.updated").value(2))
                .andExpect(jsonPath("$.batches.deleted").value(1))
                .andExpect(jsonPath("$.batches.deactivated").value(0));
        assertThat(products.findById(uuid(P_NEW))).isEmpty();
        assertThat(batches.findById(uuid(B_PUNE_2026))).isEmpty();
    }

    /**
     * What challazo-backend (branch lakshmi/auth-service-integration) sends: the items of its
     * GET /products, GET /universities and batch list responses (ProductService._to_item,
     * UniversityService._to_item and _batch_item), written by json.dumps.
     */
    static final String BACKEND_SYNC = """
            {"products": [{"id": "0a1b2c3d4e5f40718293a4b5c6d7e8f9", "name": "NIAT", "category": "NIAT", \
            "associate_all_niat_campuses": true, "profile_verification_enabled": false, "is_active": true, \
            "created_at": "2026-12-10T11:32:07.512345+05:30", "updated_at": "2026-12-10T11:32:07.512345+05:30"}, \
            {"id": "1a1b2c3d4e5f40718293a4b5c6d7e8f9", "name": "NxtWave Academy", "category": "NON_NIAT", \
            "associate_all_niat_campuses": false, "profile_verification_enabled": true, "is_active": false, \
            "created_at": null, "updated_at": null}, \
            {"id": "3a1b2c3d4e5f40718293a4b5c6d7e8f9", "name": "General", "category": "GENERAL", \
            "associate_all_niat_campuses": false, "profile_verification_enabled": false, "is_active": true, \
            "created_at": "2026-12-10T11:32:07.600000+05:30", "updated_at": "2026-12-10T11:32:07.600000+05:30"}], \
            "universities": [{"id": "5a1b2c3d4e5f40718293a4b5c6d7e8f9", "name": "NIAT Hyderabad", \
            "location": "Hyderabad", "display_label": "NIAT Hyderabad, Hyderabad", "college_type": "NIAT", \
            "total_students": 1200, "created_by": "b3c1f0e2a4d54f6e8a9b0c1d2e3f4a5b", \
            "created_at": "2026-12-11T09:00:00.000000+05:30", "updated_at": "2026-12-11T09:00:00.000000+05:30"}, \
            {"id": "6a1b2c3d4e5f40718293a4b5c6d7e8f9", "name": "Other College", "location": "Pune", \
            "display_label": "Other College, Pune", "college_type": "Non NIAT", "total_students": null, \
            "created_by": "", "created_at": "", "updated_at": ""}], \
            "batches": [{"id": "7a1b2c3d4e5f40718293a4b5c6d7e8f9", "university_id": "5a1b2c3d4e5f40718293a4b5c6d7e8f9", \
            "university_name": "NIAT Hyderabad", "name": "2024-2028", "total_students": 300, \
            "created_by": "b3c1f0e2a4d54f6e8a9b0c1d2e3f4a5b", "created_at": "2026-12-11T09:05:00.000000+05:30", \
            "updated_at": "2026-12-11T09:05:00.000000+05:30"}, \
            {"id": "8a1b2c3d4e5f40718293a4b5c6d7e8f9", "university_id": "5a1b2c3d4e5f40718293a4b5c6d7e8f9", \
            "university_name": "NIAT Hyderabad", "name": "2025-2029", "total_students": null, \
            "created_by": "", "created_at": "", "updated_at": ""}]}""";

    @Test
    void acceptsWhatTheBackendSendsInAFullSync() throws Exception {
        send(post("/internal/catalog/sync"), BACKEND_SYNC)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.created").value(3))
                .andExpect(jsonPath("$.products.replaced").value(3))
                // Its list has no NxtWave Launchpad: the seeded one is unused, so it goes.
                .andExpect(jsonPath("$.products.deleted").value(1))
                .andExpect(jsonPath("$.universities.created").value(2))
                .andExpect(jsonPath("$.batches.created").value(2));

        Map<String, Object> niat = jdbc.queryForMap(
                "SELECT name, category, associate_all_niat_campuses, is_active FROM products WHERE id = ?", uuid(P_NIAT));
        assertThat(niat).containsEntry("category", "NIAT").containsEntry("associate_all_niat_campuses", true)
                .containsEntry("is_active", true);
        Map<String, Object> academy = jdbc.queryForMap(
                "SELECT profile_verification_enabled, is_active FROM products WHERE id = ?", uuid(P_ACADEMY));
        assertThat(academy).containsEntry("profile_verification_enabled", true).containsEntry("is_active", false);
        mvc.perform(get("/universities"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(uuid(U_HYD).toString()))
                .andExpect(jsonPath("$[0].total_students").value(1200))
                .andExpect(jsonPath("$[1].college_type").value("Non NIAT"))
                .andExpect(jsonPath("$[1].total_students").doesNotExist());
        mvc.perform(get("/universities/" + uuid(U_HYD) + "/batches"))
                .andExpect(jsonPath("$[0].name").value("2024-2028"))
                .andExpect(jsonPath("$[0].total_students").value(300))
                .andExpect(jsonPath("$[1].id").value(uuid(B_HYD_2027).toString()))
                .andExpect(jsonPath("$[1].total_students").doesNotExist());
        // created_by is a Challazo user id, not a user here: not stored.
        assertThat(jdbc.queryForObject("SELECT created_by FROM universities WHERE id = ?", UUID.class, uuid(U_HYD)))
                .isNull();
    }

    @Test
    void acceptsWhatTheBackendSendsOneByOne() throws Exception {
        // push_catalog_item: PUT /internal/catalog/{kind}/{item["id"]} with the item, id included.
        send(put("/internal/catalog/products/" + P_NEW), """
                {"id": "%s", "name": "NxtWave Pro", "category": "NON_NIAT", "associate_all_niat_campuses": false, \
                "profile_verification_enabled": false, "is_active": true, \
                "created_at": "2026-12-12T10:00:00.000000+05:30", "updated_at": "2026-12-12T10:00:00.000000+05:30"}"""
                .formatted(P_NEW))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(uuid(P_NEW).toString()));
        send(put("/internal/catalog/universities/" + U_PUNE), """
                {"id": "%s", "name": "NIAT Pune", "location": "Pune", "display_label": "NIAT Pune, Pune", \
                "college_type": "NIAT", "total_students": null, "created_by": "b3c1f0e2a4d54f6e8a9b0c1d2e3f4a5b", \
                "created_at": "2026-12-12T10:01:00.000000+05:30", "updated_at": "2026-12-12T10:01:00.000000+05:30"}"""
                .formatted(U_PUNE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.display_label").value("NIAT Pune, Pune"));
        send(put("/internal/catalog/batches/" + B_PUNE_2026), """
                {"id": "%s", "university_id": "%s", "university_name": "NIAT Pune", "name": "2026-2030", \
                "total_students": 120, "created_by": "b3c1f0e2a4d54f6e8a9b0c1d2e3f4a5b", \
                "created_at": "2026-12-12T10:02:00.000000+05:30", "updated_at": "2026-12-12T10:02:00.000000+05:30"}"""
                .formatted(B_PUNE_2026, U_PUNE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.university_name").value("NIAT Pune"))
                .andExpect(jsonPath("$.total_students").value(120));
        // remove_catalog_item: DELETE with no body.
        send(delete("/internal/catalog/batches/" + B_PUNE_2026), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("deleted"));
    }

    @Test
    void fullSyncChecksItsInput() throws Exception {
        send(post("/internal/catalog/sync"), "{\"products\":[],\"universities\":[]}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("batches: Batches is required"));
        send(post("/internal/catalog/sync"),
                syncBody(List.of(), List.of(), List.of(batch(B_HYD_2026, U_HYD, "2026"))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(
                        "batches[0].university_id: University " + U_HYD + " is not in the universities list"));
        send(post("/internal/catalog/sync"), syncBody(List.of(),
                List.of(university(U_HYD, "A", "X"), university(U_HYD.toUpperCase(), "B", "Y")), List.of()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value(
                        "universities[1].id: ID " + U_HYD + " appears more than once"));
        send(post("/internal/catalog/sync"), syncBody(List.of("{\"name\":\"X\",\"category\":\"NIAT\"}"),
                List.of(), List.of()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("products[0].id: ID is required"));
    }

    @Test
    void needsTheSecret() throws Exception {
        mvc.perform(put("/internal/catalog/products/" + P_NEW).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"X\",\"category\":\"NIAT\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("INVALID_INTERNAL_SECRET"));
        mvc.perform(delete("/internal/catalog/universities/" + U_HYD).header(InternalSecretCheck.HEADER, "wrong"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/catalog/sync").contentType(MediaType.APPLICATION_JSON)
                        .content(syncBody(List.of(), List.of(), List.of())))
                .andExpect(status().isUnauthorized());
        assertThat(products.count()).isEqualTo(4);
    }
}
