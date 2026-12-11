package com.challazo.auth.access;

import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.security.Permissions;
import com.challazo.auth.user.User;

/** What a user may open, from their role (challazo-backend's permissions_for / custom_role_name). */
@Component
@Transactional(readOnly = true)
public class AccessLookup {

    private final RoleRepository roles;

    public AccessLookup(RoleRepository roles) {
        this.roles = roles;
    }

    /**
     * Super Admin: every permission. Admin: every assignable permission. Custom role: that
     * role's assignable permissions. Students and evaluators: none.
     */
    public List<String> permissionsFor(User user) {
        return switch (user.getRole()) {
            case SUPER_ADMIN -> Permissions.ALL;
            case ADMIN -> Permissions.ASSIGNABLE_KEYS;
            case CUSTOM -> customRole(user)
                    .map(role -> Permissions.ASSIGNABLE_KEYS.stream()
                            .filter(role.getPermissions()::contains)
                            .toList())
                    .orElse(List.of());
            default -> List.of();
        };
    }

    /** The custom role's name, or null for other roles. */
    public String customRoleName(User user) {
        if (user.getRole() != com.challazo.auth.user.UserRole.CUSTOM) {
            return null;
        }
        return customRole(user).map(Role::getName).filter(n -> !n.isBlank()).orElse(null);
    }

    private java.util.Optional<Role> customRole(User user) {
        String id = user.getCustomRoleId();
        return id == null || id.isBlank() ? java.util.Optional.empty() : roles.findById(id);
    }
}
