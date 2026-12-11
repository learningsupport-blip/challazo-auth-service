package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EmailSendOtpRequest(
        @NotBlank @Size(min = 8, max = 80) String sessionId,
        @NotBlank @Email @Size(max = 320) String email) {
}
