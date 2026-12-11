package com.challazo.auth.access.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.challazo.auth.common.StrongPassword;

/** role_id is "admin" or a custom role id. */
public record StaffUserCreateRequest(
        @NotBlank @Size(max = 50) String firstName,
        @NotBlank @Size(max = 50) String lastName,
        @NotBlank @Email @Size(max = 200) String email,
        @NotNull @StrongPassword String password,
        @NotBlank @Size(max = 80) String roleId) {
}
