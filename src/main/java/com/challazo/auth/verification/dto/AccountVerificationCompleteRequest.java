package com.challazo.auth.verification.dto;

import jakarta.validation.constraints.NotBlank;

/** POST /auth/verification/complete: the session from start, after verify-otp. */
public record AccountVerificationCompleteRequest(@NotBlank String sessionId) {
}
