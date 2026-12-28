package com.challazo.auth.internal;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.access.AccessService;
import com.challazo.auth.access.dto.RoleResponse;
import com.challazo.auth.internal.dto.RolePutRequest;
import com.challazo.auth.internal.dto.RoleRenameRequest;
import com.challazo.auth.internal.dto.RoleSyncRequest;

/**
 * Staff roles from challazo-backend, which is where they are edited. The role id is
 * challazo-backend's, used as given. Callers send the shared secret in X-Internal-Secret.
 */
@RestController
@RequestMapping("/internal/roles")
public class InternalRoleController {

    private final InternalSecretCheck secretCheck;
    private final AccessService access;

    public InternalRoleController(InternalSecretCheck secretCheck, AccessService access) {
        this.secretCheck = secretCheck;
        this.access = access;
    }

    /** Creates (201) or updates (200) the role. */
    @PutMapping("/{roleId}")
    public ResponseEntity<RoleResponse> put(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String roleId, @Valid @RequestBody RolePutRequest request) {
        secretCheck.check(secret);
        AccessService.PutResult result = access.putRole(roleId, request.name(), request.permissions());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.role());
    }

    /** A new id (users with the role follow) and optionally a new name. */
    @PostMapping("/{roleId}/rename")
    public RoleResponse rename(@RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String roleId, @Valid @RequestBody RoleRenameRequest request) {
        secretCheck.check(secret);
        return access.renameRole(roleId, request.newId(), request.name());
    }

    /** 204. 404 ROLE_NOT_FOUND, 409 ROLE_BUILTIN, 409 ROLE_IN_USE while users have it. */
    @DeleteMapping("/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @PathVariable String roleId) {
        secretCheck.check(secret);
        access.deleteRole(roleId);
    }

    /** Every role at once; see AccessService.syncRoles. */
    @PostMapping("/sync")
    public AccessService.SyncResult sync(
            @RequestHeader(value = InternalSecretCheck.HEADER, required = false) String secret,
            @Valid @RequestBody RoleSyncRequest request) {
        secretCheck.check(secret);
        return access.syncRoles(request.roles().stream()
                .map(r -> new AccessService.SyncedRole(r.id(), r.name(), r.permissions()))
                .toList());
    }
}
