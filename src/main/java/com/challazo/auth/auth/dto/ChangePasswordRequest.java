package com.challazo.auth.auth.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.challazo.auth.common.StrongPassword;

/** current_password is required (400 when missing, as challazo-backend does by default). */
public record ChangePasswordRequest(
        @NotNull @StrongPassword String newPassword,
        @NotNull @Size(max = 128) String confirmNewPassword,
        @Size(max = 128) String currentPassword) {

    @AssertTrue(message = "New password and confirm new password do not match")
    public boolean isConfirmNewPasswordMatching() {
        return newPassword == null || confirmNewPassword == null || newPassword.equals(confirmNewPassword);
    }
}
