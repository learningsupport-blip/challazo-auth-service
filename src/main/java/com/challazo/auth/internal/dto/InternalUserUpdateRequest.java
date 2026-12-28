package com.challazo.auth.internal.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * PATCH /internal/users/{id}. Every field is optional; a field left out (or null) is not
 * changed. An empty employee_id or mobile_number clears it.
 *
 * @param role and customRoleId as for POST /internal/users. custom_role_id alone makes the
 *     user a custom-role user with that role.
 * @param approvalStatus pending or approved; ignored for staff
 * @param mobileNumber 10 digits, optionally with +91 in front
 * @param emailVerified true marks the email verified (now), false clears it
 * @param isActive false disables the account and signs it out everywhere
 */
public record InternalUserUpdateRequest(
        @Size(min = 1, max = 50) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String firstName,
        @Size(max = 50) String lastName,
        @Size(max = 20) String role,
        @Size(max = 80) String customRoleId,
        @Size(max = 20) String approvalStatus,
        Boolean profileCompleted,
        @Size(max = 50) String employeeId,
        @Size(max = 20) String mobileNumber,
        Boolean emailVerified,
        Boolean phoneVerified,
        Boolean isActive) {
}
