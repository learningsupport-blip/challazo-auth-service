package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.challazo.auth.common.Phones;

/** Every product: mobile_number. NIAT also: university_id, batch_id and niat_id. */
public record StudentProfileCompleteRequest(
        @NotBlank @Size(min = 8, max = 80) String sessionId,
        @NotNull @Pattern(regexp = Phones.TEN_DIGITS, message = Phones.TEN_DIGITS_MESSAGE) String mobileNumber,
        @Size(max = 64) String universityId,
        @Size(max = 64) String batchId,
        @Size(max = 100) String niatId) {
}
