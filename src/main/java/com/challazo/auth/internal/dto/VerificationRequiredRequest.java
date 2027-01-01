package com.challazo.auth.internal.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/** POST /internal/users/verification-required: up to 1000 emails challazo-backend already released. */
public record VerificationRequiredRequest(@NotEmpty @Size(max = 1000) List<@NotBlank @Size(max = 320) String> emails) {
}
