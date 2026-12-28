package com.challazo.auth.auth;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.auth.dto.ForgotPasswordResetRequest;
import com.challazo.auth.auth.dto.ForgotPasswordResetResponse;
import com.challazo.auth.auth.dto.ForgotPasswordStartRequest;
import com.challazo.auth.auth.dto.ForgotPasswordStartResponse;
import com.challazo.auth.user.User;

/** Public forgot-password endpoints. The OTP itself goes through /auth/email/send-otp and verify-otp. */
@RestController
@RequestMapping("/auth/forgot-password")
public class PasswordResetController {

    private final PasswordResetService passwordReset;

    public PasswordResetController(PasswordResetService passwordReset) {
        this.passwordReset = passwordReset;
    }

    @PostMapping("/start")
    public ForgotPasswordStartResponse start(@Valid @RequestBody ForgotPasswordStartRequest request) {
        return new ForgotPasswordStartResponse(passwordReset.start(request).toString(),
                "Verification code sent to your email");
    }

    /** No login cookies: the user signs in with the new password. */
    @PostMapping("/reset")
    public ForgotPasswordResetResponse reset(@Valid @RequestBody ForgotPasswordResetRequest request) {
        User user = passwordReset.reset(request);
        return new ForgotPasswordResetResponse(user.getEmail(), "Password reset successfully. Please log in.");
    }
}
