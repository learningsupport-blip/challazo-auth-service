package com.challazo.auth.admin.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Admin edit of a user's display name. The first word becomes first_name, the rest last_name. */
public record UserUpdateRequest(
        @Size(min = 1, max = 100) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String name) {
}
