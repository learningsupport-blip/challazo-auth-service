package com.challazo.auth.settings;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.security.CurrentUser;
import com.challazo.auth.security.Permissions;
import com.challazo.auth.settings.dto.RegistrationConfigUpdate;
import com.challazo.auth.settings.dto.RegistrationStatusResponse;

/**
 * Super Admin: which verification students, evaluators and staff must pass. Only the email
 * flags take effect; mobile flags are stored for the front end (phone OTP is not built).
 */
@RestController
@RequestMapping("/super-admin/settings/registration")
@PreAuthorize(Permissions.SUPER_ADMIN)
public class RegistrationSettingsController {

    private final RegistrationSettingsService settings;

    public RegistrationSettingsController(RegistrationSettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    public RegistrationStatusResponse get() {
        return RegistrationStatusResponse.of(settings.get());
    }

    @PutMapping
    public RegistrationStatusResponse update(@Valid @RequestBody RegistrationConfigUpdate request) {
        RegistrationConfig saved = settings.save(
                new RegistrationConfig(request.student(), request.evaluator(), request.applicationAccess()),
                CurrentUser.idOrNull());
        return RegistrationStatusResponse.of(saved);
    }
}
