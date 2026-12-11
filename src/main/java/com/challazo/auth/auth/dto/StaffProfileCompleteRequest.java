package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record StaffProfileCompleteRequest(
        @NotBlank @Size(min = 8, max = 80) String sessionId,
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Size(min = 8, max = 20) String mobileNumber,
        @NotBlank @Size(max = 50) String employeeId) {
}
