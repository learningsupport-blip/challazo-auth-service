package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The portal linked mobile number. It is stored, not OTP-checked. */
public record StudentProfileStartRequest(@NotBlank @Size(min = 8, max = 20) String mobileNumber) {
}
