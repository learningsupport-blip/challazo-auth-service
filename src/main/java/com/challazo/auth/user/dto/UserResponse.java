package com.challazo.auth.user.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.challazo.auth.auth.dto.VerificationDue;
import com.challazo.auth.campus.CollegeType;
import com.challazo.auth.product.ProductCategory;
import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.UserRole;

/**
 * A user as challazo-backend's UserResponse shows it. Team fields stay null: teams are not
 * part of this service.
 */
public record UserResponse(
        UUID id,
        String firstName,
        String lastName,
        String name,
        String email,
        UserRole role,
        String niatId,
        String collegeId,
        CollegeType collegeType,
        String employeeId,
        String mobileNo,
        String teamName,
        String university,
        UUID universityId,
        String universityLocation,
        UUID batchId,
        String batchName,
        UUID productId,
        String productName,
        ProductCategory productCategory,
        Boolean isNxtwaveStudent,
        String teamLeaderName,
        List<Object> teamMembers,
        ApprovalStatus approvalStatus,
        String customRoleId,
        String customRoleName,
        List<String> permissions,
        boolean profileCompleted,
        boolean emailVerified,
        boolean phoneVerified,
        VerificationDue verificationDue,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {
}
