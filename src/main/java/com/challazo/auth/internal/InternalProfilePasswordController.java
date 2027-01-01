package com.challazo.auth.internal;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.internal.dto.ProfilePasswordChangeRequest;
import com.challazo.auth.internal.dto.ProfilePasswordImportRequest;
import com.challazo.auth.internal.dto.ProfilePasswordImportResponse;
import com.challazo.auth.internal.dto.ProfilePasswordStatusResponse;
import com.challazo.auth.internal.dto.ProfilePasswordVerifyRequest;
import com.challazo.auth.internal.dto.ProfilePasswordVerifyResponse;
import com.challazo.auth.settings.ProfilePasswordService;

/**
 * The Super Admin's Profile Password, for challazo-backend, which asks for it before Reset
 * Database and other dangerous actions. Callers send the shared secret in X-Internal-Secret.
 */
@RestController
@RequestMapping("/internal/settings/profile-password")
public class InternalProfilePasswordController {

    private final InternalSecretCheck secretCheck;
    private final ProfilePasswordService profilePassword;

    public InternalProfilePasswordController(InternalSecretCheck secretCheck, ProfilePasswordService profilePassword) {
        this.secretCheck = secretCheck;
        this.profilePassword = profilePassword;
    }

    @GetMapping
    public ProfilePasswordStatusResponse status(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret) {
        secretCheck.check(secret);
        ProfilePasswordService.Status status = profilePassword.status();
        return new ProfilePasswordStatusResponse(status.configured(), status.isDefault());
    }

    /** valid true or false; 429 PROFILE_PASSWORD_LOCKED after 5 wrong answers in 15 minutes. */
    @PostMapping("/verify")
    public ProfilePasswordVerifyResponse verify(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody ProfilePasswordVerifyRequest request) {
        secretCheck.check(secret);
        return new ProfilePasswordVerifyResponse(profilePassword.verify(request.password()));
    }

    @PutMapping
    public ProfilePasswordStatusResponse change(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody ProfilePasswordChangeRequest request) {
        secretCheck.check(secret);
        ProfilePasswordService.Status status = profilePassword.change(request.currentPassword(),
                request.newPassword(), request.changedBy());
        return new ProfilePasswordStatusResponse(status.configured(), status.isDefault());
    }

    /** One-time copy of challazo-backend's hash; 409 PROFILE_PASSWORD_ALREADY_SET once it was changed here. */
    @PostMapping("/import")
    public ProfilePasswordImportResponse importLegacy(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody ProfilePasswordImportRequest request) {
        secretCheck.check(secret);
        profilePassword.importLegacy(request.salt(), request.hash().toLowerCase(java.util.Locale.ROOT),
                request.iterations(), request.isDefault());
        return new ProfilePasswordImportResponse(true);
    }
}
