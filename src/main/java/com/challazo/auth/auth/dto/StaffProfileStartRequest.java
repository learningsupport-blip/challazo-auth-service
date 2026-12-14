package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.challazo.auth.common.Phones;

/** First login for a staff account made by the Super Admin: its email and a mobile number. */
public record StaffProfileStartRequest(
        @NotBlank @Email @Size(max = 320) String email,
        @NotNull @Pattern(regexp = Phones.TEN_DIGITS, message = Phones.TEN_DIGITS_MESSAGE) String mobileNumber) {
}
