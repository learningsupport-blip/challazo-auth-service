package com.challazo.auth.internal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** POST /internal/roles/{id}/rename. name is optional; without it the name stays. */
public record RoleRenameRequest(
        @NotBlank @Size(max = 80) String newId,
        @Size(min = 1, max = 80) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String name) {
}
