package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.challazo.auth.common.StrongPassword;

/** The new password follows the sign-up rules. */
public record ForgotPasswordResetRequest(
        @NotBlank @Size(min = 8, max = 80) String sessionId,
        @NotNull @StrongPassword String newPassword,
        @NotNull(message = "confirm_password is required") String confirmPassword) {

    @AssertTrue(message = "Password and confirm password do not match")
    public boolean isConfirmPasswordMatching() {
        return newPassword == null || confirmPassword == null || newPassword.equals(confirmPassword);
    }
}
