package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Every product: mobile_number. NIAT also: university_id, batch_id and niat_id. */
public record StudentProfileCompleteRequest(
        @NotBlank @Size(min = 8, max = 80) String sessionId,
        @NotBlank @Size(min = 8, max = 20) String mobileNumber,
        @Size(max = 64) String universityId,
        @Size(max = 64) String batchId,
        @Size(max = 100) String niatId) {
}
