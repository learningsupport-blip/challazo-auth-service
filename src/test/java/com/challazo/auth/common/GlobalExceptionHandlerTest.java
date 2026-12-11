package com.challazo.auth.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import com.challazo.auth.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(GlobalExceptionHandlerTest.ErrorTestController.class)
@Import({SecurityConfig.class, GlobalExceptionHandlerTest.ErrorTestController.class})
@WithMockUser
class GlobalExceptionHandlerTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void appExceptionUsesItsStatusCodeAndMessage() throws Exception {
        mockMvc.perform(get("/test/app-error"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail.code").value("EMAIL_TAKEN"))
                .andExpect(jsonPath("$.detail.message").value("Email is already registered"));
    }

    @Test
    void validationErrorIs422() throws Exception {
        mockMvc.perform(post("/test/validated").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("name: must not be blank"));
    }

    @Test
    void malformedJsonIs400() throws Exception {
        mockMvc.perform(post("/test/validated").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.detail.message").exists());
    }

    @Test
    void unknownPathIs404() throws Exception {
        mockMvc.perform(get("/no-such-path"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail.code").value("NOT_FOUND"));
    }

    @Test
    void wrongMethodIs405() throws Exception {
        mockMvc.perform(post("/test/app-error"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.detail.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void unexpectedErrorIs500WithoutInternals() throws Exception {
        mockMvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("Something went wrong"));
    }

    record NameRequest(@NotBlank String name) {
    }

    @RestController
    static class ErrorTestController {

        @GetMapping("/test/app-error")
        void appError() {
            throw new AppException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "Email is already registered");
        }

        @PostMapping("/test/validated")
        void validated(@Valid @RequestBody NameRequest request) {
        }

        @GetMapping("/test/boom")
        void boom() {
            throw new IllegalStateException("secret internal detail");
        }
    }
}
