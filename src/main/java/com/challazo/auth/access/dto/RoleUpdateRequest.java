package com.challazo.auth.access.dto;

import java.util.List;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Omitted fields stay as they are. */
public record RoleUpdateRequest(
        @Size(min = 1, max = 80) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String name,
        List<String> permissions) {
}
