package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

/**
 * Create a 30-minute sign-up session, or add/change the email on one (send session_id).
 * role defaults to student; evaluators must use a NxtWave email.
 */
public record RegisterStartRequest(
        @Size(max = 80) String sessionId,
        @Email @Size(max = 320) String email,
        @Size(max = 20) String mobileNumber,
        RegistrationRole role) {

    public RegistrationRole roleOrDefault() {
        return role == null ? RegistrationRole.STUDENT : role;
    }

    @AssertTrue(message = "At least one of email or mobile_number is required")
    public boolean isEmailOrMobileGiven() {
        return Emails.clean(email) != null || Emails.clean(mobileNumber) != null;
    }

    @AssertTrue(message = "Evaluator email must be a Nxtwave address (" + Emails.NXTWAVE_DOMAIN + ")")
    public boolean isEvaluatorEmailNxtwave() {
        return roleOrDefault() != RegistrationRole.EVALUATOR || Emails.isNxtwave(email);
    }
}
