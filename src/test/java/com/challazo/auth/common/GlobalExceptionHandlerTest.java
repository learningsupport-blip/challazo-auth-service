package com.challazo.auth.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.annotation.JsonValue;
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
                .andExpect(jsonPath("$.detail.message").value("name: Name must not be blank"));
    }

    @Test
    void malformedJsonIs422() throws Exception {
        mockMvc.perform(post("/test/validated").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("body: Request body must be valid JSON"));
    }

    @Test
    void missingBodyIs422() throws Exception {
        mockMvc.perform(post("/test/validated").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("body: Request body is required"));
    }

    @Test
    void unknownEnumValueIs422WithFieldName() throws Exception {
        mockMvc.perform(post("/test/typed").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"size_kind\":\"HUGE\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("size_kind: Size kind must be one of SMALL, LARGE"));
    }

    @Test
    void enumMessageUsesJsonValues() throws Exception {
        mockMvc.perform(post("/test/typed").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label_kind\":\"x\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.message").value("label_kind: Label kind must be one of Plain, Fancy one"));
    }

    @Test
    void wrongTypeIs422WithFieldName() throws Exception {
        mockMvc.perform(post("/test/typed").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"total_count\":\"many\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("total_count: Total count must be a whole number"));
    }

    @Test
    void wrongBodyShapeIs422() throws Exception {
        mockMvc.perform(post("/test/typed").contentType(MediaType.APPLICATION_JSON).content("[1, 2]"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.detail.message").value("body: Request body has an invalid value"));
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

    enum SizeKind { SMALL, LARGE }

    enum LabelKind {
        PLAIN("Plain"), FANCY("Fancy one");

        private final String label;

        LabelKind(String label) {
            this.label = label;
        }

        @JsonValue
        public String label() {
            return label;
        }
    }

    record TypedRequest(SizeKind sizeKind, LabelKind labelKind, Integer totalCount) {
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

        @PostMapping("/test/typed")
        void typed(@Valid @RequestBody TypedRequest request) {
        }

        @GetMapping("/test/boom")
        void boom() {
            throw new IllegalStateException("secret internal detail");
        }
    }
}
