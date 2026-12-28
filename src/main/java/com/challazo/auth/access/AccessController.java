package com.challazo.auth.access;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.access.dto.RoleCreateRequest;
import com.challazo.auth.access.dto.RoleResponse;
import com.challazo.auth.access.dto.RoleUpdateRequest;
import com.challazo.auth.access.dto.StaffUserCreateRequest;
import com.challazo.auth.access.dto.StaffUserResponse;
import com.challazo.auth.access.dto.StaffUserUpdateRequest;
import com.challazo.auth.common.MessageResponse;
import com.challazo.auth.security.CurrentUser;
import com.challazo.auth.security.Permissions;

/**
 * Super Admin access control: permissions, roles and staff accounts. With
 * STAFF_MANAGED_EXTERNALLY=true every create, update and delete here returns 409
 * STAFF_MANAGED_EXTERNALLY; the lists keep working.
 */
@RestController
@RequestMapping("/admin/access")
@PreAuthorize(Permissions.SUPER_ADMIN)
public class AccessController {

    private final AccessService access;
    private final StaffSettings staff;

    public AccessController(AccessService access, StaffSettings staff) {
        this.access = access;
        this.staff = staff;
    }

    @GetMapping("/permissions")
    public List<Permissions.Option> permissions() {
        return Permissions.ASSIGNABLE;
    }

    @GetMapping("/roles")
    public List<RoleResponse> roles() {
        return access.listRoles();
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    public RoleResponse createRole(@Valid @RequestBody RoleCreateRequest request) {
        staff.assertLocallyManaged();
        return access.createRole(request, CurrentUser.idOrNull());
    }

    @PatchMapping("/roles/{roleId}")
    public RoleResponse updateRole(@PathVariable String roleId, @Valid @RequestBody RoleUpdateRequest request) {
        staff.assertLocallyManaged();
        return access.updateRole(roleId, request);
    }

    @DeleteMapping("/roles/{roleId}")
    public MessageResponse deleteRole(@PathVariable String roleId) {
        staff.assertLocallyManaged();
        access.deleteRole(roleId);
        return new MessageResponse("Role deleted successfully");
    }

    @GetMapping("/users")
    public List<StaffUserResponse> users() {
        return access.listStaff();
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    public StaffUserResponse createUser(@Valid @RequestBody StaffUserCreateRequest request) {
        staff.assertLocallyManaged();
        return access.createStaff(request, CurrentUser.idOrNull());
    }

    @PatchMapping("/users/{userId}")
    public StaffUserResponse updateUser(@PathVariable UUID userId, @Valid @RequestBody StaffUserUpdateRequest request) {
        staff.assertLocallyManaged();
        return access.updateStaff(userId, request);
    }

    @DeleteMapping("/users/{userId}")
    public MessageResponse deleteUser(@PathVariable UUID userId) {
        staff.assertLocallyManaged();
        access.deleteStaff(userId);
        return new MessageResponse("User deleted successfully");
    }
}
