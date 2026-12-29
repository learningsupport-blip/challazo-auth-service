package com.challazo.auth.internal.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.challazo.auth.common.StrongPassword;

/**
 * POST /internal/users: an account made in challazo-backend (staff, evaluator or student).
 *
 * @param legacyUid optional: the challazo-backend user ID, which then works as {id} in the other
 *     internal calls. Without it the user is known by this service's own id (in the reply).
 * @param role super_admin, admin, custom, evaluator or student. May be left out when
 *     custom_role_id is sent (then it is custom).
 * @param customRoleId the role's id, as given (only for custom; "admin" makes an Admin)
 * @param approvalStatus pending or approved; evaluators and students only (staff have none)
 * @param profileCompleted default: true for super_admin and evaluator, false otherwise
 * @param password optional; without it the user sets one with forgot password
 */
public record InternalUserCreateRequest(
        @Size(max = 128) String legacyUid,
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Size(max = 50) String firstName,
        @Size(max = 50) String lastName,
        @Size(max = 20) String role,
        @Size(max = 80) String customRoleId,
        @Size(max = 20) String approvalStatus,
        Boolean profileCompleted,
        @StrongPassword String password) {

    /** Never prints the password. */
    @Override
    public String toString() {
        return "InternalUserCreateRequest[legacyUid=" + legacyUid + ", email=" + email + ", role=" + role + "]";
    }
}
