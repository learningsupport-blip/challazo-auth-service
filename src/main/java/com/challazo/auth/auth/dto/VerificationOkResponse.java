package com.challazo.auth.auth.dto;

public record VerificationOkResponse(boolean emailVerified, boolean phoneVerified, String message) {
}
