package com.challazo.auth.internal;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.auth.dto.Emails;
import com.challazo.auth.common.AppException;
import com.challazo.auth.internal.dto.InternalUserCreateRequest;
import com.challazo.auth.internal.dto.InternalUserResponse;
import com.challazo.auth.internal.dto.InternalUserUpdateRequest;
import com.challazo.auth.internal.dto.PasswordSetRequest;
import com.challazo.auth.internal.dto.UserImportRequest;
import com.challazo.auth.internal.dto.UserImportResponse;
import com.challazo.auth.internal.dto.UserLookupRequest;
import com.challazo.auth.internal.dto.VerificationRequiredRequest;
import com.challazo.auth.internal.dto.VerificationRequiredResponse;
import com.challazo.auth.migration.UserImportService;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserMapper;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.verification.VerificationReleaseService;

/**
 * Service-to-service user reads and writes, and the user import from Firebase, for
 * challazo-backend, which is where staff and evaluators are edited. No user login: callers send
 * the shared secret in X-Internal-Secret. {userId} is this service's ID (hex or hyphenated) or
 * the user's legacy_uid (challazo-backend's user ID). The writes run in a transaction of their
 * own, not in this class's read-only one.
 */
@RestController
@RequestMapping("/internal/users")
@Transactional(readOnly = true)
public class InternalUserController {

    private final InternalSecretCheck secretCheck;
    private final UserRepository users;
    private final UserMapper mapper;
    private final InternalUserService service;
    private final UserImportService importer;
    private final VerificationReleaseService release;

    public InternalUserController(InternalSecretCheck secretCheck, UserRepository users, UserMapper mapper,
            InternalUserService service, UserImportService importer, VerificationReleaseService release) {
        this.secretCheck = secretCheck;
        this.users = users;
        this.mapper = mapper;
        this.service = service;
        this.importer = importer;
        this.release = release;
    }

    /** The same body as GET /{userId}. Email matched case-insensitively; 404 USER_NOT_FOUND. */
    @GetMapping("/by-email")
    public InternalUserResponse getByEmail(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @RequestParam(required = false) String email) {
        secretCheck.check(secret);
        String normalized = Emails.normalize(email);
        if (normalized == null) {
            throw AppException.validation("email: must not be blank");
        }
        return users.findByEmailIgnoringCase(normalized).map(this::toResponse)
                .orElseThrow(() -> new AppException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
    }

    @GetMapping("/{userId}")
    public InternalUserResponse get(@RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String userId) {
        secretCheck.check(secret);
        return toResponse(service.find(userId));
    }

    /** 201 with the new user. 409 EMAIL_TAKEN / LEGACY_UID_TAKEN. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public InternalUserResponse create(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody InternalUserCreateRequest request) {
        secretCheck.check(secret);
        return toResponse(service.create(request));
    }

    /** Changes only the fields sent; returns the user. */
    @PatchMapping("/{userId}")
    @Transactional
    public InternalUserResponse update(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String userId, @Valid @RequestBody InternalUserUpdateRequest request) {
        secretCheck.check(secret);
        return toResponse(service.update(userId, request));
    }

    /** 204. Saved as BCrypt; every refresh token is revoked. */
    @PutMapping("/{userId}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void setPassword(@RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String userId, @Valid @RequestBody PasswordSetRequest request) {
        secretCheck.check(secret);
        service.setPassword(userId, request.password());
    }

    /**
     * Deletes any account except a Super Admin, with its refresh tokens and sessions. 204;
     * 404 USER_NOT_FOUND; 409 SUPER_ADMIN_DELETE_LOCKED.
     */
    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String userId) {
        secretCheck.check(secret);
        service.delete(userId);
    }

    /** The users that exist, in the order asked. Unknown ids are left out. */
    @PostMapping("/lookup")
    public List<InternalUserResponse> lookup(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody UserLookupRequest request) {
        secretCheck.check(secret);
        List<UUID> ids = List.copyOf(new LinkedHashSet<>(request.userIds()));
        var byId = users.findAllByIds(ids).stream()
                .collect(java.util.stream.Collectors.toMap(User::getId, user -> user));
        return ids.stream().filter(byId::containsKey).map(id -> toResponse(byId.get(id))).toList();
    }

    /**
     * One-time copy of the accounts challazo-backend already asked to verify: each known email
     * that is not verified gets verification_required true. Up to 1000 emails.
     */
    @PostMapping("/verification-required")
    @Transactional
    public VerificationRequiredResponse markVerificationRequired(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody VerificationRequiredRequest request) {
        secretCheck.check(secret);
        VerificationReleaseService.CopyResult result = release.markRequired(request.emails());
        return new VerificationRequiredResponse(result.updated(), result.notFound());
    }

    /**
     * Imports up to 500 Challazo users from Firebase (see UserImportService). Not in this class's
     * read-only transaction: each user is saved in a transaction of its own.
     */
    @PostMapping("/import")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public UserImportResponse importUsers(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody UserImportRequest request) {
        secretCheck.check(secret);
        return importer.importUsers(request.users());
    }

    private InternalUserResponse toResponse(User user) {
        return new InternalUserResponse(mapper.toResponse(user), user.getMobileNo(), user.isActive(),
                user.getLegacyUid());
    }
}
