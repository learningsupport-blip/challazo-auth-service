package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import com.challazo.auth.common.Phones;

/** The portal linked mobile number. It is stored, not OTP-checked. */
public record StudentProfileStartRequest(
        @NotNull @Pattern(regexp = Phones.TEN_DIGITS, message = Phones.TEN_DIGITS_MESSAGE) String mobileNumber) {
}
