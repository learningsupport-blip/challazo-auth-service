package com.challazo.auth.internal.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** POST /internal/settings/profile-password/verify. */
public record ProfilePasswordVerifyRequest(@NotNull @Size(max = 128) String password) {

    /** Never prints the password. */
    @Override
    public String toString() {
        return "ProfilePasswordVerifyRequest[password=***]";
    }
}