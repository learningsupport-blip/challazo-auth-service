package com.challazo.auth.security;

import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** The logged-in user, read from the security context. */
public final class CurrentUser {

    private CurrentUser() {
    }

    /**
     * The user's id, or null when there is no login or its name is not a UUID.
     * Once JWT login is added the name is the token's {@code sub} (the user id).
     */
    public static UUID idOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null) {
            return null;
        }
        try {
            return UUID.fromString(auth.getName());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
