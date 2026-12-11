package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** First login for a staff account made by the Super Admin: its email and a mobile number. */
public record StaffProfileStartRequest(
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Size(min = 8, max = 20) String mobileNumber) {
}
