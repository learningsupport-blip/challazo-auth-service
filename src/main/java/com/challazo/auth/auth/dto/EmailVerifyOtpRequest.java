package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record EmailVerifyOtpRequest(
        @NotBlank @Size(min = 8, max = 80) String sessionId,
        @NotNull @Pattern(regexp = "\\s*\\d{6}\\s*", message = "Code must be 6 digits") String code) {
}
