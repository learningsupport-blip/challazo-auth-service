package com.challazo.auth.access;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.access.dto.RoleCreateRequest;
import com.challazo.auth.access.dto.RoleResponse;
import com.challazo.auth.access.dto.RoleUpdateRequest;
import com.challazo.auth.access.dto.StaffUserCreateRequest;
import com.challazo.auth.access.dto.StaffUserResponse;
import com.challazo.auth.access.dto.StaffUserUpdateRequest;
import com.challazo.auth.auth.dto.Emails;
import com.challazo.auth.common.AppException;
import com.challazo.auth.common.Ist;
import com.challazo.auth.security.Permissions;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * Super Admin roles and staff accounts (challazo-backend's AccessService). A role's id is a
 * slug of its name; renaming a role changes its id and the database moves its users along.
 */
@Service
@Transactional
public class AccessService {

    static final Set<String> RESERVED_KEYS = Set.of("super_admin", "admin", "evaluator", "student", "custom");
    private static final List<UserRole> STAFF_ROLES = List.of(UserRole.SUPER_ADMIN, UserRole.ADMIN, UserRole.CUSTOM);

    private final RoleRepository roles;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;

    public AccessService(RoleRepository roles, UserRepository users, PasswordEncoder passwordEncoder) {
        this.roles = roles;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    // ----- Roles -------------------------------------------------------------

    /** Built-in roles first, then by name. */
    @Transactional(readOnly = true)
    public List<RoleResponse> listRoles() {
        return roles.findAll().stream()
                .sorted(Comparator.comparing((Role r) -> !r.isBuiltIn())
                        .thenComparing(r -> r.getName().toLowerCase(Locale.ROOT)))
                .map(AccessService::toResponse)
                .toList();
    }

    public RoleResponse createRole(RoleCreateRequest request, UUID createdBy) {
        String name = request.name().strip();
        String key = slug(name);
        assertKeyAllowed(key, null);
        Set<String> permissions = cleanPermissions(request.permissions());
        return toResponse(roles.saveAndFlush(new Role(key, name, permissions, createdBy)));
    }

    public RoleResponse updateRole(String roleId, RoleUpdateRequest request) {
        Role role = roles.findById(roleId).orElseThrow(AccessService::roleNotFound);
        if (role.isBuiltIn()) {
            throw new AppException(HttpStatus.CONFLICT, "ROLE_BUILTIN", "The Admin role cannot be changed");
        }
        String id = roleId;
        if (request.name() != null) {
            String name = request.name().strip();
            String key = slug(name);
            assertKeyAllowed(key, roleId);
            role.setName(name);
            if (request.permissions() != null) {
                role.setPermissions(cleanPermissions(request.permissions()));
            }
            roles.saveAndFlush(role);
            if (!key.equals(roleId)) {
                roles.rekey(roleId, key);
                id = key;
            }
        } else if (request.permissions() != null) {
            role.setPermissions(cleanPermissions(request.permissions()));
            roles.saveAndFlush(role);
        }
        return toResponse(roles.findById(id).orElseThrow(AccessService::roleNotFound));
    }

    public void deleteRole(String roleId) {
        Role role = roles.findById(roleId).orElseThrow(AccessService::roleNotFound);
        if (role.isBuiltIn()) {
            throw new AppException(HttpStatus.CONFLICT, "ROLE_BUILTIN", "The Admin role cannot be deleted");
        }
        if (users.existsByCustomRoleId(roleId)) {
            throw new AppException(HttpStatus.CONFLICT, "ROLE_IN_USE",
                    "Remove this role from its users before deleting it");
        }
        roles.delete(role);
    }

    // ----- Roles from Challazo (/internal/roles) ------------------------------------
    // The caller's role id is used exactly as given, never re-slugged, so custom_role_id means
    // the same role in both services.

    /** A role written by PUT /internal/roles/{id}, and whether it was new. */
    public record PutResult(RoleResponse role, boolean created) {
    }

    /**
     * Creates or updates the role with this id. 409 ROLE_BUILTIN for Admin and Student,
     * 409 ROLE_RESERVED for the other reserved keys, 400 UNKNOWN_PERMISSION.
     */
    public PutResult putRole(String roleId, String name, List<String> permissions) {
        String id = syncId(roleId, "id");
        Role existing = roles.findById(id).orElse(null);
        assertSyncable(id, existing);
        Set<String> cleaned = cleanPermissions(permissions);
        if (existing == null) {
            return new PutResult(toResponse(roles.saveAndFlush(new Role(id, name.strip(), cleaned, null))), true);
        }
        existing.setName(name.strip());
        existing.setPermissions(cleaned);
        return new PutResult(toResponse(roles.saveAndFlush(existing)), false);
    }

    /**
     * Gives the role a new id (its users and permissions follow) and, when sent, a new name.
     * 404 ROLE_NOT_FOUND, 409 ROLE_BUILTIN, ROLE_RESERVED or ROLE_EXISTS.
     */
    public RoleResponse renameRole(String roleId, String newRoleId, String name) {
        Role role = roles.findById(roleId).orElseThrow(AccessService::roleNotFound);
        assertSyncable(role.getId(), role);
        String newId = syncId(newRoleId, "new_id");
        assertSyncable(newId, null);
        if (!newId.equals(role.getId()) && roles.existsById(newId)) {
            throw new AppException(HttpStatus.CONFLICT, "ROLE_EXISTS", "A role with this id already exists");
        }
        if (name != null) {
            role.setName(name.strip());
            roles.saveAndFlush(role);
        }
        if (!newId.equals(role.getId())) {
            roles.rekey(role.getId(), newId);
        }
        return toResponse(roles.findById(newId).orElseThrow(AccessService::roleNotFound));
    }

    /** One role of POST /internal/roles/sync. */
    public record SyncedRole(String id, String name, List<String> permissions) {
    }

    /** What a role sync did. result of a problem: skipped. */
    public record SyncResult(int total, int created, int updated, int skipped, List<SyncProblem> problems) {
    }

    public record SyncProblem(String id, String result, String reason) {
    }

    /**
     * Creates or updates every role in the list. Built-in and reserved ids, unknown permission
     * keys and blank ids or names are reported and skipped; the others are still saved. Roles
     * missing from the list are left alone.
     */
    public SyncResult syncRoles(List<SyncedRole> list) {
        int created = 0;
        int updated = 0;
        List<SyncProblem> problems = new java.util.ArrayList<>();
        for (SyncedRole in : list) {
            String id = in.id();
            try {
                String name = in.name() == null ? "" : in.name().strip();
                if (name.isEmpty() || name.length() > 80) {
                    throw AppException.validation("name: must be 1 to 80 characters");
                }
                if (putRole(id, name, in.permissions()).created()) {
                    created++;
                } else {
                    updated++;
                }
            } catch (AppException e) {
                problems.add(new SyncProblem(id, "skipped", e.getCode() + ": " + e.getMessage()));
            }
        }
        return new SyncResult(list.size(), created, updated, problems.size(), problems);
    }

    /** 1 to 80 characters with no spaces around it (it is a key, used as given). */
    private static String syncId(String value, String field) {
        if (value == null || value.isEmpty() || value.length() > 80 || !value.equals(value.strip())) {
            throw AppException.validation(field + ": Role id must be 1 to 80 characters with no spaces around it");
        }
        return value;
    }

    /** 409 ROLE_BUILTIN for an existing built-in role, 409 ROLE_RESERVED for a reserved key. */
    private static void assertSyncable(String id, Role existing) {
        if (existing != null && existing.isBuiltIn()) {
            throw new AppException(HttpStatus.CONFLICT, "ROLE_BUILTIN", "Built-in roles cannot be changed");
        }
        if (RESERVED_KEYS.contains(id.toLowerCase(Locale.ROOT))) {
            throw new AppException(HttpStatus.CONFLICT, "ROLE_RESERVED", "This role id is reserved");
        }
    }

    private void assertKeyAllowed(String key, String excludeId) {
        if (RESERVED_KEYS.contains(key)) {
            throw new AppException(HttpStatus.CONFLICT, "ROLE_RESERVED", "This role name is reserved");
        }
        roles.findById(key).filter(existing -> !existing.getId().equals(excludeId)).ifPresent(existing -> {
            throw new AppException(HttpStatus.CONFLICT, "ROLE_EXISTS", "A role with this name already exists");
        });
    }

    /** Lower-case, runs of other characters become "-", "role" when nothing is left. */
    static String slug(String name) {
        String slug = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return slug.isEmpty() ? "role" : slug;
    }

    /** Trimmed, blanks and repeats dropped. 400 UNKNOWN_PERMISSION for a key that can't be assigned. */
    static Set<String> cleanPermissions(List<String> permissions) {
        Set<String> cleaned = new LinkedHashSet<>();
        for (String raw : permissions == null ? List.<String>of() : permissions) {
            String key = raw == null ? "" : raw.strip();
            if (key.isEmpty()) {
                continue;
            }
            if (!Permissions.ASSIGNABLE_KEY_SET.contains(key)) {
                throw new AppException(HttpStatus.BAD_REQUEST, "UNKNOWN_PERMISSION", "Unknown permission: " + key);
            }
            cleaned.add(key);
        }
        return cleaned;
    }

    static RoleResponse toResponse(Role role) {
        List<String> permissions = Permissions.ASSIGNABLE_KEYS.stream().filter(role.getPermissions()::contains).toList();
        return new RoleResponse(role.getId(), role.getName(), role.getKey(), role.isBuiltIn(), role.isAssignable(),
                permissions, role.getSummary(), Ist.of(role.getCreatedAt()), Ist.of(role.getUpdatedAt()));
    }

    // ----- Staff users ---------------------------------------------------------

    /** Super Admin, Admin and custom-role accounts, newest first. */
    @Transactional(readOnly = true)
    public List<StaffUserResponse> listStaff() {
        Map<String, String> names = roleNames();
        return users.findByRoleIn(STAFF_ROLES).stream()
                .sorted(Comparator.comparing(User::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(user -> toResponse(user, names))
                .toList();
    }

    /** A new login that must complete its profile on first sign-in. */
    public StaffUserResponse createStaff(StaffUserCreateRequest request, UUID createdBy) {
        Role role = assignableRole(request.roleId());
        String email = Emails.normalize(request.email());
        if (users.existsByEmail(email)) {
            throw new AppException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "Email is already registered");
        }
        User user = new User(email, passwordEncoder.encode(request.password()), request.firstName().strip(),
                request.lastName().strip(), UserRole.ADMIN);
        assign(user, role);
        user.setProfileCompleted(false);
        user.setCreatedBy(createdBy);
        return toResponse(users.saveAndFlush(user), roleNames());
    }

    public StaffUserResponse updateStaff(UUID userId, StaffUserUpdateRequest request) {
        User user = requireStaff(userId);
        user.setFirstName(request.firstName().strip());
        user.setLastName(request.lastName().strip());
        String roleId = Emails.clean(request.roleId());
        if (user.getRole() == UserRole.SUPER_ADMIN) {
            if (roleId != null) {
                throw new AppException(HttpStatus.CONFLICT, "SUPER_ADMIN_ROLE_LOCKED",
                        "A Super Admin role cannot be changed");
            }
        } else {
            if (roleId == null) {
                throw new AppException(HttpStatus.BAD_REQUEST, "ROLE_ID_REQUIRED", "role_id is required");
            }
            assign(user, assignableRole(roleId));
        }
        return toResponse(users.saveAndFlush(user), roleNames());
    }

    public void deleteStaff(UUID userId) {
        User user = requireStaff(userId);
        if (user.getRole() == UserRole.SUPER_ADMIN) {
            throw new AppException(HttpStatus.CONFLICT, "SUPER_ADMIN_DELETE_LOCKED",
                    "A Super Admin account cannot be deleted");
        }
        users.delete(user);
    }

    private User requireStaff(UUID userId) {
        return users.findById(userId).filter(u -> u.getRole().isStaff()).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
    }

    private Role assignableRole(String roleId) {
        return roles.findById(roleId.strip()).filter(Role::isAssignable).orElseThrow(AccessService::roleNotFound);
    }

    /** The built-in admin role makes an Admin; any other role a custom-role user. */
    private static void assign(User user, Role role) {
        if (Role.ADMIN_ID.equals(role.getKey())) {
            user.setRole(UserRole.ADMIN);
            user.setCustomRoleId(null);
        } else {
            user.setRole(UserRole.CUSTOM);
            user.setCustomRoleId(role.getId());
        }
    }

    private Map<String, String> roleNames() {
        return roles.findAll().stream().collect(Collectors.toMap(Role::getId, Role::getName));
    }

    private static StaffUserResponse toResponse(User user, Map<String, String> roleNames) {
        String customRoleId = user.getCustomRoleId();
        return new StaffUserResponse(user.getId(), user.getFirstName(), user.getLastName(), user.getName(),
                user.getEmail(), user.getRole(), customRoleId,
                customRoleId == null ? null : roleNames.get(customRoleId),
                user.getCreatedAt() == null ? null : Ist.of(user.getCreatedAt()));
    }

    private static AppException roleNotFound() {
        return new AppException(HttpStatus.NOT_FOUND, "ROLE_NOT_FOUND", "Role not found");
    }
}
