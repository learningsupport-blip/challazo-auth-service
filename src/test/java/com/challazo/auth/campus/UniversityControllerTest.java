package com.challazo.auth.campus;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.challazo.auth.campus.dto.BatchCreateRequest;
import com.challazo.auth.campus.dto.BatchResponse;
import com.challazo.auth.campus.dto.BatchUpdateRequest;
import com.challazo.auth.campus.dto.UniversityCreateRequest;
import com.challazo.auth.campus.dto.UniversityResponse;
import com.challazo.auth.campus.dto.UniversityUpdateRequest;
import com.challazo.auth.catalog.CatalogSettings;
import com.challazo.auth.common.AppException;
import com.challazo.auth.config.SecurityConfig;
import com.challazo.auth.security.Permissions;

@WebMvcTest(UniversityController.class)
@Import({SecurityConfig.class, CatalogSettings.class})
class UniversityControllerTest {

    static final UUID UNI = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID BATCH = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final UUID ADMIN_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    static final OffsetDateTime AT = OffsetDateTime.of(2026, 12, 11, 10, 0, 0, 0, ZoneOffset.ofHoursMinutes(5, 30));
    static final UniversityResponse CAMPUS = new UniversityResponse(UNI, "NIAT Campus", "Hyderabad",
            "NIAT Campus, Hyderabad", CollegeType.NIAT, null, ADMIN_ID, true, AT, AT);
    static final BatchResponse BATCH_2024 = new BatchResponse(BATCH, UNI, "NIAT Campus", "2024-2028", 60,
            ADMIN_ID, true, AT, AT);

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    UniversityService universities;

    @MockitoBean
    BatchService batches;

    // ----- public -------------------------------------------------------------

    @Test
    void listIsPublic() throws Exception {
        when(universities.list()).thenReturn(List.of(CAMPUS));

        mockMvc.perform(get("/universities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(UNI.toString()))
                .andExpect(jsonPath("$[0].display_label").value("NIAT Campus, Hyderabad"))
                .andExpect(jsonPath("$[0].college_type").value("NIAT"))
                .andExpect(jsonPath("$[0].total_students").isEmpty())
                .andExpect(jsonPath("$[0].created_by").value(ADMIN_ID.toString()))
                .andExpect(jsonPath("$[0].created_at").value("2026-12-11T10:00:00+05:30"));
    }

    @Test
    void getOneIsPublicAnd404WhenUnknown() throws Exception {
        when(universities.get(UNI)).thenThrow(
                new AppException(HttpStatus.NOT_FOUND, "UNKNOWN_UNIVERSITY", "University not found"));

        mockMvc.perform(get("/universities/" + UNI))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("UNKNOWN_UNIVERSITY"));
    }

    @Test
    void batchesArePublic() throws Exception {
        when(batches.list(UNI)).thenReturn(List.of(BATCH_2024));

        mockMvc.perform(get("/universities/" + UNI + "/batches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].university_id").value(UNI.toString()))
                .andExpect(jsonPath("$[0].university_name").value("NIAT Campus"))
                .andExpect(jsonPath("$[0].name").value("2024-2028"))
                .andExpect(jsonPath("$[0].total_students").value(60));
    }

    // ----- 401 / 403 ----------------------------------------------------------

    @Test
    void adminEndpointsNeedLogin() throws Exception {
        for (MockHttpServletRequestBuilder request : adminRequests()) {
            mockMvc.perform(request).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail.code").value("NOT_AUTHENTICATED"));
        }
        verifyNoInteractions(universities, batches);
    }

    @Test
    @WithMockUser(authorities = Permissions.PRODUCT_MANAGEMENT)
    void otherPermissionIsForbidden() throws Exception {
        for (MockHttpServletRequestBuilder request : adminRequests()) {
            mockMvc.perform(request).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.detail.code").value("ADMIN_ACCESS_REQUIRED"));
        }
        verifyNoInteractions(universities, batches);
    }

    @Test
    @WithMockUser(authorities = Permissions.UNIVERSITY_MANAGEMENT)
    void universityPermissionDoesNotCoverBatches() throws Exception {
        mockMvc.perform(json(post("/universities/" + UNI + "/batches"), "{\"name\":\"X\",\"total_students\":1}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(batches);
    }

    // ----- universities ---------------------------------------------------------

    @Test
    @WithMockUser(username = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", authorities = Permissions.UNIVERSITY_MANAGEMENT)
    void createReturns201AndRecordsTheCreator() throws Exception {
        when(universities.create(any(), any())).thenReturn(CAMPUS);

        mockMvc.perform(json(post("/universities"), "{\"name\":\"NIAT Campus\",\"location\":\"Hyderabad\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(UNI.toString()));
        verify(universities).create(new UniversityCreateRequest("NIAT Campus", "Hyderabad", null, null), ADMIN_ID);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void createAcceptsNonNiatLabel() throws Exception {
        when(universities.create(any(), isNull())).thenReturn(CAMPUS);

        mockMvc.perform(json(post("/universities"),
                        "{\"name\":\"Partner\",\"location\":\"Pune\",\"college_type\":\"Non NIAT\"}"))
                .andExpect(status().isCreated());
        verify(universities).create(new UniversityCreateRequest("Partner", "Pune", CollegeType.NON_NIAT, null), null);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void createRejectsHeadcountForNonNiat() throws Exception {
        mockMvc.perform(json(post("/universities"),
                        "{\"name\":\"Partner\",\"location\":\"Pune\",\"college_type\":\"Non NIAT\",\"total_students\":10}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(universities);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void unknownCollegeTypeIs422() throws Exception {
        mockMvc.perform(json(post("/universities"),
                        "{\"name\":\"A\",\"location\":\"B\",\"college_type\":\"NON_NIAT\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("college_type: College type must be one of NIAT, Non NIAT"));
        mockMvc.perform(json(patch("/universities/" + UNI), "{\"college_type\":\"Other\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("college_type: College type must be one of NIAT, Non NIAT"));
        verifyNoInteractions(universities);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void createRequiresNameAndLocation() throws Exception {
        mockMvc.perform(json(post("/universities"), "{\"name\":\" \"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(universities);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void updateTellsOmittedHeadcountFromNull() throws Exception {
        when(universities.update(eq(UNI), any())).thenReturn(CAMPUS);

        mockMvc.perform(json(patch("/universities/" + UNI), "{\"location\":\"Delhi\"}")).andExpect(status().isOk());
        verify(universities).update(UNI, new UniversityUpdateRequest(null, "Delhi", null));

        mockMvc.perform(json(patch("/universities/" + UNI), "{\"total_students\":null}")).andExpect(status().isOk());
        verify(universities).update(UNI, new UniversityUpdateRequest(null, null, null).withTotalStudents(null));

        mockMvc.perform(json(patch("/universities/" + UNI), "{\"total_students\":300}")).andExpect(status().isOk());
        verify(universities).update(UNI, new UniversityUpdateRequest(null, null, null).withTotalStudents(300));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void updateValidatesHeadcount() throws Exception {
        mockMvc.perform(json(patch("/universities/" + UNI), "{\"total_students\":0}"))
                .andExpect(status().isUnprocessableContent());
        verifyNoInteractions(universities);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void updateConflictKeepsErrorShape() throws Exception {
        when(universities.update(eq(UNI), any())).thenThrow(new AppException(HttpStatus.CONFLICT, "UNIVERSITY_EXISTS",
                "A university with this name and location already exists"));

        mockMvc.perform(json(patch("/universities/" + UNI), "{\"name\":\"Other\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("UNIVERSITY_EXISTS"))
                .andExpect(jsonPath("$.detail.message").value("A university with this name and location already exists"));
    }

    @Test
    @WithMockUser(roles = "SUPER_ADMIN")
    void deleteReturnsMessage() throws Exception {
        mockMvc.perform(delete("/universities/" + UNI))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("University deleted successfully"));
        verify(universities).delete(UNI);
    }

    // ----- batches -----------------------------------------------------------

    @Test
    @WithMockUser(authorities = Permissions.BATCH_MANAGEMENT)
    void createBatchReturns201() throws Exception {
        when(batches.create(eq(UNI), any(), isNull())).thenReturn(BATCH_2024);

        mockMvc.perform(json(post("/universities/" + UNI + "/batches"), "{\"name\":\"2024-2028\",\"total_students\":60}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(BATCH.toString()));
        verify(batches).create(UNI, new BatchCreateRequest("2024-2028", 60), null);
    }

    @Test
    @WithMockUser(authorities = Permissions.BATCH_MANAGEMENT)
    void createBatchNeedsTotalStudents() throws Exception {
        mockMvc.perform(json(post("/universities/" + UNI + "/batches"), "{\"name\":\"2024-2028\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("total_students: Total students is required"));
        verifyNoInteractions(batches);
    }

    @Test
    @WithMockUser(authorities = Permissions.BATCH_MANAGEMENT)
    void nonNumericStrengthIs422() throws Exception {
        mockMvc.perform(json(post("/universities/" + UNI + "/batches"), "{\"name\":\"X\",\"total_students\":\"sixty\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("total_students: Total students must be a whole number"));
        mockMvc.perform(json(post("/universities/" + UNI + "/batches"), "{\"name\":"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("body: Request body must be valid JSON"));
        verifyNoInteractions(batches);
    }

    @Test
    @WithMockUser(authorities = Permissions.BATCH_MANAGEMENT)
    void updateBatch() throws Exception {
        when(batches.update(eq(UNI), eq(BATCH), any())).thenReturn(BATCH_2024);

        mockMvc.perform(json(patch("/universities/" + UNI + "/batches/" + BATCH), "{\"name\":\"2024-28\"}"))
                .andExpect(status().isOk());
        verify(batches).update(UNI, BATCH, new BatchUpdateRequest("2024-28", null));
    }

    @Test
    @WithMockUser(authorities = Permissions.BATCH_MANAGEMENT)
    void updateBatchOfAnotherUniversityIs409() throws Exception {
        when(batches.update(eq(UNI), eq(BATCH), any())).thenThrow(new AppException(HttpStatus.CONFLICT,
                "BATCH_UNIVERSITY_MISMATCH", "This batch does not belong to the selected university"));

        mockMvc.perform(json(patch("/universities/" + UNI + "/batches/" + BATCH), "{\"name\":\"X\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("BATCH_UNIVERSITY_MISMATCH"));
    }

    @Test
    @WithMockUser(authorities = Permissions.BATCH_MANAGEMENT)
    void deleteBatch() throws Exception {
        mockMvc.perform(delete("/universities/" + UNI + "/batches/" + BATCH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Batch deleted successfully"));
        verify(batches).delete(UNI, BATCH);
    }

    @Test
    @WithMockUser(authorities = Permissions.BATCH_MANAGEMENT)
    void deleteUnknownBatchIs404() throws Exception {
        doThrow(new AppException(HttpStatus.NOT_FOUND, "UNKNOWN_BATCH", "Batch not found")).when(batches).delete(UNI, BATCH);

        mockMvc.perform(delete("/universities/" + UNI + "/batches/" + BATCH))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("UNKNOWN_BATCH"));
    }

    private static List<MockHttpServletRequestBuilder> adminRequests() {
        return List.of(
                json(post("/universities"), "{\"name\":\"A\",\"location\":\"B\"}"),
                json(patch("/universities/" + UNI), "{}"),
                delete("/universities/" + UNI),
                json(post("/universities/" + UNI + "/batches"), "{\"name\":\"X\",\"total_students\":1}"),
                json(patch("/universities/" + UNI + "/batches/" + BATCH), "{\"name\":\"X\"}"),
                delete("/universities/" + UNI + "/batches/" + BATCH));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
