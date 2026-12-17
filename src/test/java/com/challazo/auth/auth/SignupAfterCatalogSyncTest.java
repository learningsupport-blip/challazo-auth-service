package com.challazo.auth.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;

import com.challazo.auth.TestEmailSender;
import com.challazo.auth.TestcontainersConfiguration;
import com.challazo.auth.internal.InternalSecretCheck;

/**
 * Sign-up after the catalog sync, with every request committing for real.
 *
 * <p>Not an {@code @IntegrationTest}: there every test runs in one rolled-back transaction, which
 * the services join, so they never commit and a transaction marked rollback-only goes unnoticed.
 * That is how POST /auth/register/complete could return 500 (UnexpectedRollbackException) in a
 * running app while the tests passed. The extra property gives this class its own Spring context
 * and PostgreSQL container, so what it commits doesn't reach other tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "test.isolated-context=signup-after-catalog-sync")
class SignupAfterCatalogSyncTest {

    // Challazo's IDs, 32 hex characters, as challazo-backend sends them.
    static final String NIAT = "faaea3900f345ac680348e0941f6ba3e";
    static final String NIAT_UUID = "faaea390-0f34-5ac6-8034-8e0941f6ba3e";
    static final String ACADEMY = "0c6f7b8e2d1a5e4f9b3c2a1d0e9f8a7b";
    static final String LAUNCHPAD = "1d7a8c9f3e2b5f6a0c4d3b2e1f0a9b8c";
    static final String GENERAL = "2e8b9d0a4f3c5a7b1d5e4c3f2a1b0c9d";
    static final String CAMPUS = "3f9c0e1b5a4d5b8c2e6f5d4a3b2c1d0e";
    static final String OTHER_CAMPUS = "4a0d1f2c6b5e5c9d3f7a6e5b4c3d2e1f";
    static final String BATCH = "5b1e2a3d7c6f5d0e4a8b7f6c5d4e3f2a";
    static final String OTHER_BATCH = "6c2f3b4e8d7a5e1f5b9c8a7d6e5f4a3b";

    /** challazo-backend's sync_catalog body: its list responses as they are. */
    static final String CATALOG = """
            {"products": [\
            {"id": "%s", "name": "NIAT", "category": "NIAT", "associate_all_niat_campuses": true, \
            "profile_verification_enabled": false, "is_active": true, "created_at": "2026-12-10T11:32:07.512345+05:30", \
            "updated_at": "2026-12-10T11:32:07.512345+05:30"}, \
            {"id": "%s", "name": "NxtWave Academy", "category": "NON_NIAT", "associate_all_niat_campuses": false, \
            "profile_verification_enabled": false, "is_active": true, "created_at": null, "updated_at": null}, \
            {"id": "%s", "name": "NxtWave Launchpad", "category": "NON_NIAT", "associate_all_niat_campuses": false, \
            "profile_verification_enabled": false, "is_active": false, "created_at": null, "updated_at": null}, \
            {"id": "%s", "name": "General", "category": "GENERAL", "associate_all_niat_campuses": false, \
            "profile_verification_enabled": false, "is_active": true, "created_at": null, "updated_at": null}], \
            "universities": [\
            {"id": "%s", "name": "NIAT Hyderabad", "location": "Hyderabad", "display_label": "NIAT Hyderabad, Hyderabad", \
            "college_type": "NIAT", "total_students": 1200, "created_by": "", "created_at": "", "updated_at": ""}, \
            {"id": "%s", "name": "NIAT Pune", "location": "Pune", "display_label": "NIAT Pune, Pune", \
            "college_type": "NIAT", "total_students": null, "created_by": "", "created_at": "", "updated_at": ""}], \
            "batches": [\
            {"id": "%s", "university_id": "%s", "university_name": "NIAT Hyderabad", "name": "2024-2028", \
            "total_students": 300, "created_by": "", "created_at": "", "updated_at": ""}, \
            {"id": "%s", "university_id": "%s", "university_name": "NIAT Pune", "name": "2024-2028", \
            "total_students": null, "created_by": "", "created_at": "", "updated_at": ""}]}"""
            .formatted(NIAT, ACADEMY, LAUNCHPAD, GENERAL, CAMPUS, OTHER_CAMPUS, BATCH, CAMPUS, OTHER_BATCH,
                    OTHER_CAMPUS);

    @Autowired
    MockMvc mvc;

    @Autowired
    TestEmailSender mail;

    @Autowired
    PlatformTransactionManager transactionManager;

    SignupSteps steps;

    @BeforeEach
    void syncCatalog() throws Exception {
        steps = new SignupSteps(mvc, mail);
        // Runs before every test; after the first it only updates.
        mvc.perform(post("/internal/catalog/sync").header(InternalSecretCheck.HEADER, "test-internal-secret")
                        .contentType(MediaType.APPLICATION_JSON).content(CATALOG))
                .andExpect(status().isOk());
    }

    private ResultActions register(String email, boolean nxtwave, String productId) throws Exception {
        return steps.completeStudent(steps.verifiedSession(email, "student"), email, nxtwave, productId);
    }

    private ResultActions authed(String token, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
            String body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request);
    }

    private static String token(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.access_token");
    }

    private String profileSession(String token, String mobile) throws Exception {
        String body = authed(token, post("/auth/student-profile/start"), "{\"mobile_number\":\"" + mobile + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.session_id");
    }

    private static String profileBody(String session, String mobile, String campus, String batch, String niatId) {
        return """
                {"session_id":"%s","mobile_number":"%s","university_id":"%s","batch_id":"%s","niat_id":"%s"}"""
                .formatted(session, mobile, campus, batch, niatId);
    }

    @Test
    void niatStudentSignsUpAndCompletesTheProfileWithChallazosIds() throws Exception {
        String token = token(register("niat@example.com", true, NIAT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile_completed").value(false)));
        authed(token, get("/auth/me"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.product_id").value(NIAT_UUID))
                .andExpect(jsonPath("$.product_name").value("NIAT"))
                .andExpect(jsonPath("$.product_category").value("NIAT"));

        String session = profileSession(token, "9876500101");
        authed(token, post("/auth/student-profile/complete"), profileBody(session, "9876500101", CAMPUS, BATCH, "NIAT-101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.university").value("NIAT Hyderabad"))
                .andExpect(jsonPath("$.batch_name").value("2024-2028"))
                .andExpect(jsonPath("$.profile_completed").value(true));
    }

    @Test
    void nonNiatStudentsSignUpWithChallazosIds() throws Exception {
        String academy = token(register("academy@example.com", true, ACADEMY).andExpect(status().isOk()));
        authed(academy, get("/auth/me"), null)
                .andExpect(jsonPath("$.product_name").value("NxtWave Academy"))
                .andExpect(jsonPath("$.product_category").value("NON_NIAT"));
        // The hyphenated form of the same ID works too.
        register("academy2@example.com", true, "0c6f7b8e-2d1a-5e4f-9b3c-2a1d0e9f8a7b").andExpect(status().isOk());
        // Not a NxtWave student: Challazo's General product.
        String general = token(register("general@example.com", false, null).andExpect(status().isOk()));
        authed(general, get("/auth/me"), null)
                .andExpect(jsonPath("$.product_name").value("General"))
                .andExpect(jsonPath("$.product_category").value("GENERAL"));
    }

    @Test
    void businessErrorsKeepTheirStatusInsteadOf500() throws Exception {
        register("inactive@example.com", true, LAUNCHPAD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PRODUCT_INACTIVE"));
        register("unknown@example.com", true, "ffffffffffffffffffffffffffffffff")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("PRODUCT_NOT_FOUND"));
        register("garbage@example.com", true, "not-an-id")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("PRODUCT_NOT_FOUND"));
        register("general-picked@example.com", true, GENERAL)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("PRODUCT_NOT_SELECTABLE"));

        // The same from profile completion (campuses and batches come from read-only services too).
        String token = token(register("profile-errors@example.com", true, NIAT).andExpect(status().isOk()));
        String session = profileSession(token, "9876500102");
        authed(token, post("/auth/student-profile/complete"),
                profileBody(session, "9876500102", "eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee", BATCH, "NIAT-102"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("UNKNOWN_UNIVERSITY"));
        authed(token, post("/auth/student-profile/complete"),
                profileBody(session, "9876500102", CAMPUS, OTHER_BATCH, "NIAT-102"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("BATCH_UNIVERSITY_MISMATCH"));
        // Nothing was half-saved: the same session still completes the profile.
        authed(token, post("/auth/student-profile/complete"), profileBody(session, "9876500102", CAMPUS, BATCH, "NIAT-102"))
                .andExpect(status().isOk());
    }

    @Test
    void anInnerFailureDoesNotDoomTheOuterTransaction() {
        assertThat(transactionManager).isInstanceOf(AbstractPlatformTransactionManager.class);
        assertThat(((AbstractPlatformTransactionManager) transactionManager).isGlobalRollbackOnParticipationFailure())
                .isFalse();
    }
}
