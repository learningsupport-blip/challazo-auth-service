package com.challazo.auth.auth;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.access.AccessLookup;
import com.challazo.auth.auth.dto.ChangePasswordRequest;
import com.challazo.auth.auth.dto.Emails;
import com.challazo.auth.auth.dto.LoginRequest;
import com.challazo.auth.auth.dto.LoginResponse;
import com.challazo.auth.auth.dto.ProfileUpdateRequest;
import com.challazo.auth.common.AppException;
import com.challazo.auth.security.TokenService;
import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserMapper;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;
import com.challazo.auth.user.dto.UserResponse;
import com.challazo.auth.verification.AccountVerification;

/** Login, token refresh, password change and the signed-in user's own profile. */
@Service
@Transactional(noRollbackFor = AppException.class)
public class AuthService {

    /** A login (or refresh): the response body and the new refresh token for the cookie. */
    public record Session(LoginResponse body, String refreshToken) {
    }

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final PasswordCheck passwordCheck;
    private final TokenService tokens;
    private final RefreshTokenService refreshTokens;
    private final AccessLookup access;
    private final UserMapper mapper;
    private final AccountVerification verification;
    private final Clock clock;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, PasswordCheck passwordCheck,
            TokenService tokens, RefreshTokenService refreshTokens, AccessLookup access, UserMapper mapper,
            AccountVerification verification, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.passwordCheck = passwordCheck;
        this.tokens = tokens;
        this.refreshTokens = refreshTokens;
        this.access = access;
        this.mapper = mapper;
        this.verification = verification;
        this.clock = clock;
    }

    /**
     * 401 INVALID_CREDENTIALS for a wrong email or password, then 403 ACCOUNT_DISABLED or
     * 403 EVALUATOR_PENDING. A migrated user's right Firebase password is saved as BCrypt.
     */
    public Session login(LoginRequest request, String userAgent) {
        User user = users.findByEmail(Emails.normalize(request.email())).orElse(null);
        if (!passwordCheck.matches(user, request.password())) {
            throw new AppException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
        }
        assertCanSignIn(user);
        user.setLastLoginAt(clock.instant());
        return newSession(user, userAgent, "Login successful");
    }

    /** A new access token and a rotated refresh token. */
    public Session refresh(String refreshToken, String userAgent) {
        RefreshToken current = refreshTokens.findUsable(refreshToken);
        User user = users.findById(current.getUserId()).orElseThrow(() ->
                new AppException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Session expired. Please log in again."));
        assertCanSignIn(user);
        RefreshTokenService.Issued next = refreshTokens.rotate(refreshToken, userAgent);
        return new Session(loginResponse(user, "Token refreshed"), next.value());
    }

    public void logout(String refreshToken) {
        refreshTokens.revoke(refreshToken);
    }

    /** Signs the user in after sign-up or a completed profile: new access and refresh tokens. */
    public Session newSession(User user, String userAgent, String message) {
        RefreshTokenService.Issued refresh = refreshTokens.issue(user.getId(), userAgent);
        return new Session(loginResponse(user, message), refresh.value());
    }

    /**
     * The current password must be right (BCrypt, or a migrated user's Firebase hash). Every refresh
     * token is revoked, so all devices sign in again.
     */
    public void changePassword(UUID userId, ChangePasswordRequest request) {
        User user = require(userId);
        if (request.currentPassword() == null || request.currentPassword().isEmpty()) {
            throw new AppException(HttpStatus.BAD_REQUEST, "CURRENT_PASSWORD_REQUIRED", "current_password is required");
        }
        if (!passwordCheck.matches(user, request.currentPassword())) {
            throw new AppException(HttpStatus.UNAUTHORIZED, "CURRENT_PASSWORD_INCORRECT", "Current password is incorrect");
        }
        user.replacePassword(passwordEncoder.encode(request.newPassword()));
        refreshTokens.revokeAll(userId);
    }

    @Transactional(readOnly = true)
    public User require(UUID userId) {
        return (userId == null ? Optional.<User>empty() : users.findById(userId)).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
    }

    /**
     * GET /auth/me. Mapped here, inside the transaction: the user's product is lazy and can't
     * be read once the transaction is over.
     */
    @Transactional(readOnly = true)
    public UserResponse me(UUID userId) {
        return mapper.toResponse(require(userId));
    }

    /** PATCH /auth/me: name, and employee ID for staff and evaluators (ignored for students). */
    public UserResponse updateProfile(UUID userId, ProfileUpdateRequest request) {
        User user = require(userId);
        user.setFirstName(request.firstName().strip());
        user.setLastName(request.lastName().strip());
        if (request.employeeId() != null && user.getRole() != UserRole.STUDENT) {
            String employeeId = request.employeeId().strip();
            if (employeeId.isEmpty()) {
                throw new AppException(HttpStatus.BAD_REQUEST, "EMPLOYEE_ID_REQUIRED", "Employee ID is required");
            }
            users.findByEmployeeId(employeeId).filter(other -> !other.getId().equals(userId)).ifPresent(other -> {
                throw new AppException(HttpStatus.CONFLICT, "EMPLOYEE_ID_TAKEN", "Employee ID is already registered");
            });
            user.setEmployeeId(employeeId);
        }
        return mapper.toResponse(users.saveAndFlush(user));
    }

    private static void assertCanSignIn(User user) {
        if (!user.isActive()) {
            throw new AppException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "This account is disabled");
        }
        if (user.getRole() == UserRole.EVALUATOR && UserMapper.approvalStatus(user) != ApprovalStatus.APPROVED) {
            throw new AppException(HttpStatus.FORBIDDEN, "EVALUATOR_PENDING", "Evaluator account pending admin approval");
        }
    }

    /** challazo-backend's LoginResponse fields plus a fresh access token. */
    private LoginResponse loginResponse(User user, String message) {
        TokenService.AccessToken token = tokens.issue(user);
        return new LoginResponse(user.getId().toString(), user.getEmail(), user.getName(), user.getRole(),
                UserMapper.approvalStatus(user), user.getCustomRoleId(), access.customRoleName(user),
                access.permissionsFor(user), user.isProfileCompleted(), verification.dueFor(user), message,
                token.value(), "Bearer", token.expiresIn());
    }
}
