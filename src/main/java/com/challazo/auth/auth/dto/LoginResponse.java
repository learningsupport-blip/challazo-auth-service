package com.challazo.auth.auth.dto;

import java.util.List;

import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.UserRole;

/**
 * Body of login and sign-up, with challazo-backend's LoginResponse fields. Instead of its
 * session cookie and csrf_token it carries the access token (send it as
 * "Authorization: Bearer ..."); the refresh token is in an httpOnly cookie.
 */
public record LoginResponse(
        String userId,
        String email,
        String name,
        UserRole role,
        ApprovalStatus approvalStatus,
        String customRoleId,
        String customRoleName,
        List<String> permissions,
        boolean profileCompleted,
        VerificationDue verificationDue,
        String message,
        String accessToken,
        String tokenType,
        Long expiresIn) {
}
