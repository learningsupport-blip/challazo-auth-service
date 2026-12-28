package com.challazo.auth.internal;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.admin.AdminUserService;
import com.challazo.auth.catalog.CatalogIds;
import com.challazo.auth.common.AppException;
import com.challazo.auth.internal.dto.InternalUserResponse;
import com.challazo.auth.internal.dto.UserImportRequest;
import com.challazo.auth.internal.dto.UserImportResponse;
import com.challazo.auth.internal.dto.UserLookupRequest;
import com.challazo.auth.migration.UserImportService;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserMapper;
import com.challazo.auth.user.UserRepository;

/**
 * Service-to-service user reads, student delete and the user import from Firebase, for
 * challazo-backend. No user login: callers send the shared secret in X-Internal-Secret.
 */
@RestController
@RequestMapping("/internal/users")
@Transactional(readOnly = true)
public class InternalUserController {

    private final InternalSecretCheck secretCheck;
    private final UserRepository users;
    private final UserMapper mapper;
    private final AdminUserService adminUsers;
    private final UserImportService importer;

    public InternalUserController(InternalSecretCheck secretCheck, UserRepository users, UserMapper mapper,
            AdminUserService adminUsers, UserImportService importer) {
        this.secretCheck = secretCheck;
        this.users = users;
        this.mapper = mapper;
        this.adminUsers = adminUsers;
        this.importer = importer;
    }

    /** {userId}: this service's ID (hex or hyphenated) or a migrated user's legacy_uid (Firebase user ID). */
    @GetMapping("/{userId}")
    public InternalUserResponse get(@RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String userId) {
        secretCheck.check(secret);
        return toResponse(require(userId));
    }

    /**
     * Deletes a student, as Student Management does (refresh tokens and sign-up / profile sessions
     * too). {userId} as for GET. 204; 404 USER_NOT_FOUND; 409 NOT_A_STUDENT for anyone else.
     */
    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String userId) {
        secretCheck.check(secret);
        adminUsers.deleteStudent(require(userId).getId());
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

    /** By this service's ID first, then by legacy_uid. 404 USER_NOT_FOUND. */
    private User require(String userId) {
        String raw = userId == null ? "" : userId.strip();
        Optional<User> user = CatalogIds.tryParse(raw).flatMap(users::findById);
        if (user.isEmpty() && !raw.isEmpty()) {
            user = users.findByLegacyUid(raw);
        }
        return user.orElseThrow(() -> new AppException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
    }

    private InternalUserResponse toResponse(User user) {
        return new InternalUserResponse(mapper.toResponse(user), user.getMobileNo(), user.isActive(),
                user.getLegacyUid());
    }
}
