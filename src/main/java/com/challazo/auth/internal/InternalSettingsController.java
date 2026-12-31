package com.challazo.auth.internal;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.settings.RegistrationConfig;
import com.challazo.auth.settings.RegistrationSettingsService;
import com.challazo.auth.settings.dto.RegistrationConfigUpdate;
import com.challazo.auth.settings.dto.RegistrationStatusResponse;

/**
 * Settings from challazo-backend, which is where the Super Admin changes them. Callers send the
 * shared secret in X-Internal-Secret.
 */
@RestController
@RequestMapping("/internal/settings")
public class InternalSettingsController {

    private final InternalSecretCheck secretCheck;
    private final RegistrationSettingsService registration;

    public InternalSettingsController(InternalSecretCheck secretCheck, RegistrationSettingsService registration) {
        this.secretCheck = secretCheck;
        this.registration = registration;
    }

    /** The same body and reply as PUT /super-admin/settings/registration. */
    @PutMapping("/registration")
    public RegistrationStatusResponse putRegistration(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody RegistrationConfigUpdate request) {
        secretCheck.check(secret);
        RegistrationConfig saved = registration.save(
                new RegistrationConfig(request.student(), request.evaluator(), request.applicationAccess()), null);
        return RegistrationStatusResponse.of(saved);
    }
}
