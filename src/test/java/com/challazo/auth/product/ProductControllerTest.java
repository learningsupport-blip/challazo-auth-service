package com.challazo.auth.product;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

import com.challazo.auth.catalog.CatalogSettings;
import com.challazo.auth.common.AppException;
import com.challazo.auth.config.SecurityConfig;
import com.challazo.auth.product.dto.ProductCreateRequest;
import com.challazo.auth.product.dto.ProductResponse;
import com.challazo.auth.product.dto.ProductUpdateRequest;
import com.challazo.auth.product.dto.PublicProductResponse;
import com.challazo.auth.security.Permissions;

@WebMvcTest(ProductController.class)
@Import({SecurityConfig.class, CatalogSettings.class})
class ProductControllerTest {

    static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final OffsetDateTime AT = OffsetDateTime.of(2026, 12, 11, 10, 0, 0, 0, ZoneOffset.ofHoursMinutes(5, 30));
    static final ProductResponse NIAT = new ProductResponse(ID, "NIAT", ProductCategory.NIAT, true, false, true, AT, AT);

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ProductService service;

    // ----- public ---------------------------------------------------------

    @Test
    void signupListIsPublic() throws Exception {
        when(service.listForSignup()).thenReturn(List.of(new PublicProductResponse(ID, "NIAT", ProductCategory.NIAT)));

        mockMvc.perform(get("/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(ID.toString()))
                .andExpect(jsonPath("$[0].name").value("NIAT"))
                .andExpect(jsonPath("$[0].category").value("NIAT"))
                .andExpect(jsonPath("$[0].is_active").doesNotExist());
    }

    // ----- 401 without login ------------------------------------------------

    @Test
    void adminEndpointsNeedLogin() throws Exception {
        mockMvc.perform(get("/products/admin")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("NOT_AUTHENTICATED"));
        mockMvc.perform(post("/products").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/products/" + ID).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/products/" + ID)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    // ----- 403 without permission -----------------------------------------

    @Test
    @WithMockUser(authorities = Permissions.UNIVERSITY_MANAGEMENT)
    void otherPermissionIsForbidden() throws Exception {
        mockMvc.perform(get("/products/admin")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("ADMIN_ACCESS_REQUIRED"));
        mockMvc.perform(delete("/products/" + ID)).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    // ----- admin ------------------------------------------------------------

    @Test
    @WithMockUser(authorities = Permissions.PRODUCT_MANAGEMENT)
    void adminListReturnsAllFieldsInSnakeCase() throws Exception {
        when(service.listAll()).thenReturn(List.of(NIAT));

        mockMvc.perform(get("/products/admin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].associate_all_niat_campuses").value(true))
                .andExpect(jsonPath("$[0].profile_verification_enabled").value(false))
                .andExpect(jsonPath("$[0].is_active").value(true))
                .andExpect(jsonPath("$[0].created_at").value("2026-12-11T10:00:00+05:30"))
                .andExpect(jsonPath("$[0].updated_at").exists());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void createReturns201() throws Exception {
        when(service.create(any())).thenReturn(NIAT);

        mockMvc.perform(post("/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"NIAT\",\"category\":\"NIAT\",\"associate_all_niat_campuses\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(ID.toString()));
        verify(service).create(new ProductCreateRequest("NIAT", ProductCategory.NIAT, true, null, null));
    }

    @Test
    @WithMockUser(roles = "SUPER_ADMIN")
    void createValidatesTheBody() throws Exception {
        mockMvc.perform(post("/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  \"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(service);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void unknownCategoryIs422() throws Exception {
        mockMvc.perform(post("/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"X\",\"category\":\"OTHER\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("category: Category must be one of NIAT, NON_NIAT, GENERAL"));
        mockMvc.perform(patch("/products/" + ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"is_active\":\"maybe\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("is_active: Active must be true or false"));
        verifyNoInteractions(service);
    }

    @Test
    @WithMockUser(authorities = Permissions.PRODUCT_MANAGEMENT)
    void createConflictKeepsErrorShape() throws Exception {
        when(service.create(any())).thenThrow(
                new AppException(HttpStatus.CONFLICT, "GENERAL_PRODUCT_EXISTS", "Only one General product can exist"));

        mockMvc.perform(post("/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Open\",\"category\":\"GENERAL\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("GENERAL_PRODUCT_EXISTS"))
                .andExpect(jsonPath("$.detail.message").value("Only one General product can exist"));
    }

    @Test
    @WithMockUser(authorities = Permissions.PRODUCT_MANAGEMENT)
    void updatePassesOnlySentFields() throws Exception {
        when(service.update(eq(ID), any())).thenReturn(NIAT);

        mockMvc.perform(patch("/products/" + ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"is_active\":false}"))
                .andExpect(status().isOk());
        verify(service).update(ID, new ProductUpdateRequest(null, null, null, null, false));
    }

    @Test
    @WithMockUser(authorities = Permissions.PRODUCT_MANAGEMENT)
    void updateRejectsBlankName() throws Exception {
        mockMvc.perform(patch("/products/" + ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isUnprocessableContent());
        verifyNoInteractions(service);
    }

    @Test
    @WithMockUser(authorities = Permissions.PRODUCT_MANAGEMENT)
    void deleteReturnsMessage() throws Exception {
        mockMvc.perform(delete("/products/" + ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Product deleted successfully"));
        verify(service).delete(ID);
    }

    @Test
    @WithMockUser(authorities = Permissions.PRODUCT_MANAGEMENT)
    void deleteRefusedWhileUsersExist() throws Exception {
        doThrow(new AppException(HttpStatus.CONFLICT, "PRODUCT_HAS_USERS", "Students are registered on this product"))
                .when(service).delete(ID);

        mockMvc.perform(delete("/products/" + ID))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("PRODUCT_HAS_USERS"));
    }
}
