package com.challazo.auth.internal.dto;

import com.fasterxml.jackson.annotation.JsonAlias;

/**
 * One Challazo (Firebase) user for POST /internal/users/import. Everything is optional here; the
 * import reports what it can't use. IDs of products, campuses and batches: hex or hyphenated.
 *
 * @param role student, evaluator, admin, super_admin, or a custom staff role's name or key
 *     ("custom" with custom_role_id works too). Empty: a student.
 * @param profileCompleted staff and students; Super Admins and evaluators always count as complete
 * @param employeeId staff and evaluators; one another user has is left out and reported
 * @param firebasePasswordHash Firebase's modified scrypt hash, base64, as Firebase exports it
 * @param firebaseSalt the user's salt, base64
 */
public record ImportedUser(
        String legacyUid,
        String email,
        String firstName,
        String lastName,
        String role,
        String customRoleId,
        String productId,
        String universityId,
        String batchId,
        String niatId,
        @JsonAlias("mobile_no") String mobileNumber,
        Boolean profileCompleted,
        String approvalStatus,
        Boolean isActive,
        String employeeId,
        Boolean phoneVerified,
        String createdAt,
        String firebasePasswordHash,
        String firebaseSalt) {

    /** Never prints the hash or the salt. */
    @Override
    public String toString() {
        return "ImportedUser[legacyUid=" + legacyUid + ", email=" + email + ", role=" + role + "]";
    }
}
