package com.challazo.auth.internal.dto;

import jakarta.validation.constraints.NotNull;

import com.challazo.auth.common.StrongPassword;

/** PUT /internal/users/{id}/password. Same password rules as sign-up. */
public record PasswordSetRequest(@NotNull @StrongPassword String password) {

    /** Never prints the password. */
    @Override
    public String toString() {
        return "PasswordSetRequest[password=***]";
    }
}
