package com.challazo.auth.auth.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import com.challazo.auth.user.dto.UserResponse;

/** The updated user (same fields as /auth/me) plus new tokens with profile_completed true. */
public record ProfileCompleteResponse(
        @JsonUnwrapped UserResponse user,
        String accessToken,
        String tokenType,
        long expiresIn) {
}
