package com.challazo.auth.internal.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * PUT /internal/settings/profile-password. The length of new_password is checked by the service
 * (400 PROFILE_PASSWORD_INVALID), after current_password.
 *
 * @param changedBy who changed it: this service's user id or the challazo-backend uid
 */
public record ProfilePasswordChangeRequest(
        @NotNull @Size(max = 128) String currentPassword,
        @NotNull String newPassword,
        @Size(max = 320) String changedBy) {

    /** Never prints the passwords. */
    @Override
    public String toString() {
        return "ProfilePasswordChangeRequest[currentPassword=***, newPassword=***, changedBy=" + changedBy + "]";
    }
}