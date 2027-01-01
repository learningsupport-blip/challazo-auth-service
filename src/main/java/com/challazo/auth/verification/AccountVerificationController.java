package com.challazo.auth.verification;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.security.CurrentUser;
import com.challazo.auth.user.dto.UserResponse;
import com.challazo.auth.verification.dto.AccountVerificationCompleteRequest;
import com.challazo.auth.verification.dto.AccountVerificationStartResponse;

/**
 * The "Verify your account" popup for a signed-in user whose verification_due.email is true:
 * start, then the usual POST /auth/email/send-otp and /auth/email/verify-otp, then complete.
 */
@RestController
@RequestMapping("/auth/verification")
public class AccountVerificationController {

    private final AccountVerificationService service;

    public AccountVerificationController(AccountVerificationService service) {
        this.service = service;
    }

    @PostMapping("/start")
    public AccountVerificationStartResponse start() {
        return service.start(CurrentUser.idOrNull());
    }

    /** The user, as GET /auth/me shows it, with the email verified. */
    @PostMapping("/complete")
    public UserResponse complete(@Valid @RequestBody AccountVerificationCompleteRequest request) {
        return service.complete(CurrentUser.idOrNull(), request.sessionId());
    }
}
