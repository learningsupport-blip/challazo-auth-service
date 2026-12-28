package com.challazo.auth.internal.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import com.challazo.auth.user.dto.UserResponse;

/**
 * The user as /auth/me shows it, plus what challazo-backend needs to build its current user:
 * is_active, mobile_number (the same value as mobile_no, under challazo-backend's name) and
 * legacy_uid (the Firebase user ID of a migrated user, null otherwise).
 */
public record InternalUserResponse(@JsonUnwrapped UserResponse user, String mobileNumber, boolean isActive,
        String legacyUid) {
}
