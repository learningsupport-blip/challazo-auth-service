package com.challazo.auth.auth.dto;

/** Email helpers shared by the request DTOs. */
public final class Emails {

    /** Evaluators must sign up with a NxtWave address. */
    public static final String NXTWAVE_DOMAIN = "@nxtwave.co.in";

    private Emails() {
    }

    /** Trimmed and lower-case, or null for null/blank. */
    public static String normalize(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.strip().toLowerCase();
    }

    public static boolean isNxtwave(String email) {
        String normalized = normalize(email);
        return normalized == null || normalized.endsWith(NXTWAVE_DOMAIN);
    }

    /** Trimmed, or null for null/blank. */
    public static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
