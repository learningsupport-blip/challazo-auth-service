package com.challazo.auth.auth.dto;

/** challazo-backend's fields, plus new tokens with profile_completed true. */
public record StaffProfileCompleteResponse(
        String message,
        boolean profileCompleted,
        String email,
        String mobileNo,
        String employeeId,
        boolean emailVerified,
        boolean phoneVerified,
        String accessToken,
        String tokenType,
        long expiresIn) {
}
