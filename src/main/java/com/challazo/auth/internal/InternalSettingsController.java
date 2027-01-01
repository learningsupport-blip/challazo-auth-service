package com.challazo.auth.internal;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.internal.dto.VerificationReleaseRequest;
import com.challazo.auth.settings.RegistrationConfig;
import com.challazo.auth.settings.RegistrationSettingsService;
import com.challazo.auth.settings.dto.RegistrationConfigUpdate;
import com.challazo.auth.settings.dto.RegistrationStatusResponse;
import com.challazo.auth.verification.VerificationReleaseService;

/**
 * Settings from challazo-backend, which is where the Super Admin changes them: the registration
 * switches and the "Verify your account" release. Callers send the shared secret in
 * X-Internal-Secret. Every answer is the switches with pending_count, released_count and
 * released_now.
 */
@RestController
@RequestMapping("/internal/settings/registration")
public class InternalSettingsController {

    private final InternalSecretCheck secretCheck;
    private final RegistrationSettingsService registration;
    private final VerificationReleaseService release;

    public InternalSettingsController(InternalSecretCheck secretCheck, RegistrationSettingsService registration,
            VerificationReleaseService release) {
        this.secretCheck = secretCheck;
        this.registration = registration;
        this.release = release;
    }

    /** The stored switches and counts; released_now is 0. */
    @GetMapping
    public RegistrationStatusResponse getRegistration(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret) {
        secretCheck.check(secret);
        return release.status();
    }

    /** The same body as PUT /super-admin/settings/registration. */
    @PutMapping
    public RegistrationStatusResponse putRegistration(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody RegistrationConfigUpdate request) {
        secretCheck.check(secret);
        RegistrationConfig saved = registration.save(
                new RegistrationConfig(request.student(), request.evaluator(), request.applicationAccess()), null);
        return release.status(saved);
    }

    /** Asks the oldest batch_size waiting accounts to verify at their next login. */
    @PostMapping("/release")
    public RegistrationStatusResponse releaseVerification(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody VerificationReleaseRequest request) {
        secretCheck.check(secret);
        return release.release(request.batchSize(), request.releasedBy());
    }
}
