package com.challazo.auth.internal.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * POST /internal/settings/profile-password/import: challazo-backend's profile_password_salt,
 * profile_password_hash (hex), the PBKDF2 iterations it used (PROFILE_PASSWORD_PBKDF2_ITERATIONS,
 * 120000 by default) and is_default_profile_password.
 */
public record ProfilePasswordImportRequest(
        @NotBlank @Size(max = 256) String salt,
        @NotBlank @Size(max = 256) @Pattern(regexp = "^([0-9a-fA-F]{2})+$") String hash,
        @NotNull @Min(1) @Max(5_000_000) Integer iterations,
        @NotNull Boolean isDefault) {

    /** Never prints the hash. */
    @Override
    public String toString() {
        return "ProfilePasswordImportRequest[salt=***, hash=***, iterations=" + iterations
                + ", isDefault=" + isDefault + "]";
    }
}