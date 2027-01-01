package com.challazo.auth.user;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.access.AccessLookup;
import com.challazo.auth.common.Ist;
import com.challazo.auth.user.dto.UserResponse;
import com.challazo.auth.verification.AccountVerification;

/** User entity to API response (challazo-backend's to_user_response). */
@Component
@Transactional(readOnly = true)
public class UserMapper {

    private final AccessLookup access;
    private final AccountVerification verification;

    public UserMapper(AccessLookup access, AccountVerification verification) {
        this.access = access;
        this.verification = verification;
    }

    public UserResponse toResponse(User user) {
        return new UserResponse(
                user.getId(),
                user.getFirstName(),
                user.getLastName(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                user.getNiatId(),
                user.getCollegeId(),
                user.getCollegeType(),
                user.getEmployeeId(),
                user.getMobileNo(),
                null,
                user.getUniversityName(),
                user.getUniversity() == null ? null : user.getUniversity().getId(),
                user.getUniversityLocation(),
                user.getBatch() == null ? null : user.getBatch().getId(),
                user.getBatchName(),
                user.getProduct() == null ? null : user.getProduct().getId(),
                user.getProduct() == null ? null : user.getProduct().getName(),
                user.getProduct() == null ? null : user.getProduct().getCategory(),
                user.getNxtwaveStudent(),
                null,
                null,
                approvalStatus(user),
                user.getCustomRoleId(),
                access.customRoleName(user),
                access.permissionsFor(user),
                user.isProfileCompleted(),
                user.isEmailVerified(),
                user.isPhoneVerified(),
                verification.dueFor(user),
                user.getCreatedAt() == null ? null : Ist.of(user.getCreatedAt()),
                user.getUpdatedAt() == null ? null : Ist.of(user.getUpdatedAt()));
    }

    /** Evaluators: theirs or pending. Students: theirs or approved. Staff: none. */
    public static ApprovalStatus approvalStatus(User user) {
        return switch (user.getRole()) {
            case EVALUATOR -> user.getApprovalStatus() == null ? ApprovalStatus.PENDING : user.getApprovalStatus();
            case STUDENT -> user.getApprovalStatus() == null ? ApprovalStatus.APPROVED : user.getApprovalStatus();
            default -> null;
        };
    }
}
