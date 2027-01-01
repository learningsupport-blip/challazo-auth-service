package com.challazo.auth.internal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * POST /internal/settings/registration/release.
 *
 * @param batchSize 1–500 (outside that is 400 INVALID_BATCH_SIZE, as in challazo-backend)
 * @param releasedBy who asked (the Super Admin's email), saved on each released account
 */
public record VerificationReleaseRequest(@NotNull Integer batchSize, @NotBlank @Size(max = 320) String releasedBy) {
}
