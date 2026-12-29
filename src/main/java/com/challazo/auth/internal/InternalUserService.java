package com.challazo.auth.internal;

import java.time.Clock;
import java.util.Locale;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.access.Role;
import com.challazo.auth.access.RoleRepository;
import com.challazo.auth.auth.RefreshTokenRepository;
import com.challazo.auth.auth.RefreshTokenService;
import com.challazo.auth.auth.dto.Emails;
import com.challazo.auth.catalog.CatalogIds;
import com.challazo.auth.common.AppException;
import com.challazo.auth.common.Phones;
import com.challazo.auth.internal.dto.InternalUserCreateRequest;
import com.challazo.auth.internal.dto.InternalUserUpdateRequest;
import com.challazo.auth.otp.VerificationService;
import com.challazo.auth.otp.VerificationSessionRepository;
import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * Accounts edited in challazo-backend (staff, evaluators, students): create, change, set the
 * password, delete. {id} is this service's user ID or the user's legacy_uid.
 *
 * <ul>
 *   <li>Roles: super_admin, admin, custom (with custom_role_id, an existing assignable role),
 *       evaluator, student. A Super Admin's role can't be changed and a Super Admin can't be deleted.</li>
 *   <li>approval_status applies to evaluators and students; staff have none.</li>
 *   <li>Super Admins and evaluators have no profile setup flow, so their profile is always complete.</li>
 * </ul>
 */
@Service
@Transactional
public class InternalUserService {

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final RefreshTokenRepository refreshTokens;
    private final VerificationSessionRepository sessions;
    private final VerificationService verification;
    private final Clock clock;

    public InternalUserService(UserRepository users, RoleRepository roles, PasswordEncoder passwordEncoder,
            RefreshTokenService refreshTokenService, RefreshTokenRepository refreshTokens,
            VerificationSessionRepository sessions, VerificationService verification, Clock clock) {
        this.users = users;
        this.roles = roles;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokenService = refreshTokenService;
        this.refreshTokens = refreshTokens;
        this.sessions = sessions;
        this.verification = verification;
        this.clock = clock;
    }

    /** By this service's ID (hex or hyphenated) first, then by legacy_uid. 404 USER_NOT_FOUND. */
    @Transactional(readOnly = true)
    public User find(String userId) {
        String raw = userId == null ? "" : userId.strip();
        Optional<User> user = CatalogIds.tryParse(raw).flatMap(users::findById);
        if (user.isEmpty() && !raw.isEmpty()) {
            user = users.findByLegacyUid(raw);
        }
        return user.orElseThrow(() -> new AppException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
    }

    /** 409 EMAIL_TAKEN or LEGACY_UID_TAKEN; role errors as in {@link #assignment}. */
    public User create(InternalUserCreateRequest request) {
        String legacyUid = Emails.clean(request.legacyUid()); // optional; blank counts as absent
        String email = Emails.normalize(request.email());
        if (users.existsByEmail(email)) {
            throw new AppException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "An account with this email already exists");
        }
        if (legacyUid != null && users.findByLegacyUid(legacyUid).isPresent()) {
            throw new AppException(HttpStatus.CONFLICT, "LEGACY_UID_TAKEN",
                    "An account with this legacy_uid already exists");
        }
        Assignment assignment = assignment(request.role(), request.customRoleId());
        if (assignment == null) {
            throw AppException.validation("role: role or custom_role_id is required");
        }
        String password = request.password() == null ? null : passwordEncoder.encode(request.password());
        User user = new User(email, password, request.firstName().strip(),
                request.lastName() == null ? "" : request.lastName().strip(), assignment.role());
        user.setCustomRoleId(assignment.customRoleId());
        user.setLegacyUid(legacyUid);
        applyApproval(user, approvalStatus(request.approvalStatus()));
        // Default: accounts with a profile flow (admin, custom, student) go through it at first login.
        setProfileCompleted(user, request.profileCompleted() != null
                ? request.profileCompleted() : !hasProfileFlow(assignment.role()));
        return users.saveAndFlush(user);
    }

    /** Changes only what is sent. See InternalUserUpdateRequest. */
    public User update(String userId, InternalUserUpdateRequest request) {
        User user = find(userId);
        if (request.firstName() != null) {
            user.setFirstName(request.firstName().strip());
        }
        if (request.lastName() != null) {
            user.setLastName(request.lastName().strip());
        }

        Assignment assignment = assignment(request.role(), request.customRoleId());
        if (assignment != null) {
            if (user.getRole() == UserRole.SUPER_ADMIN && assignment.role() != UserRole.SUPER_ADMIN) {
                throw new AppException(HttpStatus.CONFLICT, "SUPER_ADMIN_ROLE_LOCKED",
                        "A Super Admin role cannot be changed");
            }
            user.setRole(assignment.role());
            user.setCustomRoleId(assignment.customRoleId());
            if (!hasProfileFlow(assignment.role())) {
                user.setProfileCompleted(true);
            }
        }
        if (assignment != null || request.approvalStatus() != null) {
            applyApproval(user, approvalStatus(request.approvalStatus()));
        }
        if (request.profileCompleted() != null) {
            setProfileCompleted(user, request.profileCompleted());
        }

        if (request.employeeId() != null) {
            String employeeId = Emails.clean(request.employeeId());
            if (employeeId != null) {
                users.findByEmployeeId(employeeId).filter(other -> !other.getId().equals(user.getId()))
                        .ifPresent(other -> {
                            throw new AppException(HttpStatus.CONFLICT, "EMPLOYEE_ID_TAKEN",
                                    "Employee ID is already registered");
                        });
            }
            user.setEmployeeId(employeeId);
        }
        if (request.mobileNumber() != null) {
            String raw = Emails.clean(request.mobileNumber());
            String phone = null;
            if (raw != null) {
                phone = Phones.tenDigits(raw.startsWith("+91") ? raw.substring(3) : raw, "mobile_number");
                if (verification.isPhoneTaken(phone, user.getId())) {
                    throw new AppException(HttpStatus.CONFLICT, "PHONE_TAKEN",
                            "An account with this mobile number already exists");
                }
            }
            user.setMobileNo(phone);
        }
        if (request.emailVerified() != null) {
            if (!request.emailVerified()) {
                user.setEmailVerifiedAt(null);
            } else if (user.getEmailVerifiedAt() == null) {
                user.setEmailVerifiedAt(clock.instant());
            }
        }
        if (request.phoneVerified() != null) {
            user.setPhoneVerified(request.phoneVerified());
        }
        if (request.isActive() != null) {
            user.setActive(request.isActive());
            if (!request.isActive()) {
                refreshTokenService.revokeAll(user.getId());
            }
        }
        return users.saveAndFlush(user);
    }

    /** BCrypt; any Firebase hash goes; every refresh token is revoked. */
    public void setPassword(String userId, String password) {
        User user = find(userId);
        user.replacePassword(passwordEncoder.encode(password));
        users.saveAndFlush(user);
        refreshTokenService.revokeAll(user.getId());
    }

    /**
     * Deletes any account except a Super Admin (409 SUPER_ADMIN_DELETE_LOCKED), with its refresh
     * tokens and its sign-up / profile / reset sessions.
     */
    public void delete(String userId) {
        User user = find(userId);
        if (user.getRole() == UserRole.SUPER_ADMIN) {
            throw new AppException(HttpStatus.CONFLICT, "SUPER_ADMIN_DELETE_LOCKED",
                    "A Super Admin account cannot be deleted");
        }
        refreshTokens.deleteAllForUser(user.getId());
        sessions.deleteForUser(user.getId(), user.getEmail());
        users.delete(user);
        users.flush();
    }

    // ----- Rules ----------------------------------------------------------------

    record Assignment(UserRole role, String customRoleId) {
    }

    /**
     * The role to give, or null when neither role nor custom_role_id is sent. 400 INVALID_ROLE,
     * 400 CUSTOM_ROLE_ID_REQUIRED, 404 ROLE_NOT_FOUND (unknown or not assignable).
     */
    private Assignment assignment(String rawRole, String rawCustomRoleId) {
        String value = Emails.clean(rawRole);
        String customRoleId = Emails.clean(rawCustomRoleId);
        if (value == null && customRoleId == null) {
            return null;
        }
        UserRole role;
        if (value == null) {
            role = UserRole.CUSTOM;
        } else {
            try {
                role = UserRole.fromValue(value.toLowerCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new AppException(HttpStatus.BAD_REQUEST, "INVALID_ROLE",
                        "role must be super_admin, admin, custom, evaluator or student");
            }
        }
        if (role != UserRole.CUSTOM) {
            if (customRoleId != null) {
                throw new AppException(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "custom_role_id is only for role custom");
            }
            return new Assignment(role, null);
        }
        if (customRoleId == null) {
            throw new AppException(HttpStatus.BAD_REQUEST, "CUSTOM_ROLE_ID_REQUIRED",
                    "custom_role_id is required for role custom");
        }
        Role found = roles.findById(customRoleId).filter(Role::isAssignable).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "ROLE_NOT_FOUND", "Role not found"));
        // The built-in admin role makes an Admin, as on the Super Admin's staff form.
        return Role.ADMIN_ID.equals(found.getId())
                ? new Assignment(UserRole.ADMIN, null)
                : new Assignment(UserRole.CUSTOM, found.getId());
    }

    /** pending or approved (any case), or null when not sent. 400 INVALID_APPROVAL_STATUS. */
    private static ApprovalStatus approvalStatus(String raw) {
        String value = Emails.clean(raw);
        if (value == null) {
            return null;
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "pending" -> ApprovalStatus.PENDING;
            case "approved" -> ApprovalStatus.APPROVED;
            default -> throw new AppException(HttpStatus.BAD_REQUEST, "INVALID_APPROVAL_STATUS",
                    "approval_status must be pending or approved");
        };
    }

    /**
     * Staff: none. Evaluators and students: the one sent, else the one they have, else pending
     * (evaluators) or approved (students). Approving an approved evaluator is fine.
     */
    private static void applyApproval(User user, ApprovalStatus given) {
        if (user.getRole().isStaff()) {
            user.setApprovalStatus(null);
            return;
        }
        if (given != null) {
            user.setApprovalStatus(given);
        } else if (user.getApprovalStatus() == null) {
            user.setApprovalStatus(user.getRole() == UserRole.EVALUATOR ? ApprovalStatus.PENDING : ApprovalStatus.APPROVED);
        }
    }

    /** 400 PROFILE_NOT_REQUIRED for false on a Super Admin or evaluator: they have no profile flow. */
    private static void setProfileCompleted(User user, boolean completed) {
        if (!completed && !hasProfileFlow(user.getRole())) {
            throw new AppException(HttpStatus.BAD_REQUEST, "PROFILE_NOT_REQUIRED",
                    "Super Admin and evaluator accounts have no profile setup; profile_completed must be true");
        }
        user.setProfileCompleted(completed);
    }

    /** Admin and custom-role staff (staff profile) and students (student profile). */
    private static boolean hasProfileFlow(UserRole role) {
        return role == UserRole.ADMIN || role == UserRole.CUSTOM || role == UserRole.STUDENT;
    }
}
