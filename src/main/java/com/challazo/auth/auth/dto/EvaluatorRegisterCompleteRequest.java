package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.challazo.auth.common.StrongPassword;

/** Evaluator sign-up. NxtWave email only; the account waits for admin approval. */
public record EvaluatorRegisterCompleteRequest(
        @NotBlank @Size(min = 8, max = 80) String sessionId,
        @NotBlank @Size(max = 50) String firstName,
        @NotBlank @Size(max = 50) String lastName,
        @NotBlank @Size(max = 50) String employeeId,
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Size(min = 8, max = 20) String mobileNumber,
        @NotNull @StrongPassword String password,
        String confirmPassword) {

    @AssertTrue(message = "Evaluator email must be a Nxtwave address (" + Emails.NXTWAVE_DOMAIN + ")")
    public boolean isEmailNxtwave() {
        return Emails.isNxtwave(email);
    }

    @AssertTrue(message = "Password and confirm password do not match")
    public boolean isConfirmPasswordMatching() {
        return password == null || confirmPassword == null || password.equals(confirmPassword);
    }
}
