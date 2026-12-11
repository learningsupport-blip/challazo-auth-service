package com.challazo.auth.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.challazo.auth.common.GlobalExceptionHandler;
import com.challazo.auth.security.Permissions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(SecurityConfigTest.SecuredTestController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, SecurityConfigTest.SecuredTestController.class})
class SecurityConfigTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void protectedEndpointWithoutLoginIs401() throws Exception {
        mockMvc.perform(post("/test/secured"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail.code").value("NOT_AUTHENTICATED"))
                .andExpect(jsonPath("$.detail.message").value("Not authenticated"));
    }

    @Test
    void publicPathWithoutLoginIsAllowed() throws Exception {
        mockMvc.perform(get("/products")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(authorities = "batch_management")
    void wrongPermissionIs403() throws Exception {
        mockMvc.perform(post("/test/secured"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail.code").value("ADMIN_ACCESS_REQUIRED"));
    }

    @Test
    @WithMockUser(authorities = Permissions.PRODUCT_MANAGEMENT)
    void matchingPermissionIsAllowed() throws Exception {
        mockMvc.perform(post("/test/secured")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminRoleIsAllowed() throws Exception {
        mockMvc.perform(post("/test/secured")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(roles = "SUPER_ADMIN")
    void superAdminRoleIsAllowed() throws Exception {
        mockMvc.perform(post("/test/secured")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void studentRoleIs403() throws Exception {
        mockMvc.perform(post("/test/secured")).andExpect(status().isForbidden());
    }

    @RestController
    static class SecuredTestController {

        @GetMapping("/products")
        void publicProducts() {
        }

        @PostMapping("/test/secured")
        @PreAuthorize(Permissions.CAN_MANAGE_PRODUCTS)
        void secured() {
        }
    }
}
