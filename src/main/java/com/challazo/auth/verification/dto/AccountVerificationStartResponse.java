package com.challazo.auth.verification.dto;

/** POST /auth/verification/start. email_required is always true: only the email is verified. */
public record AccountVerificationStartResponse(String sessionId, String email, boolean emailRequired) {
}
