package com.challazo.auth.internal.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import com.challazo.auth.user.dto.UserResponse;

/** The user as /auth/me shows it, plus is_active. */
public record InternalUserResponse(@JsonUnwrapped UserResponse user, boolean isActive) {
}
