package com.challazo.auth.access.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** role_id is required except for a Super Admin, whose role can't change. */
public record StaffUserUpdateRequest(
        @NotBlank @Size(max = 50) String firstName,
        @NotBlank @Size(max = 50) String lastName,
        @Size(max = 80) String roleId) {
}
