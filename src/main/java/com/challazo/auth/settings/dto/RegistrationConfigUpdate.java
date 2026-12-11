package com.challazo.auth.settings.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import com.challazo.auth.settings.RegistrationConfig.RoleVerificationSettings;

/** PUT /super-admin/settings/registration. A flag left out means on. */
public record RegistrationConfigUpdate(
        @NotNull @Valid RoleVerificationSettings student,
        @NotNull @Valid RoleVerificationSettings evaluator,
        @NotNull @Valid RoleVerificationSettings applicationAccess) {
}
