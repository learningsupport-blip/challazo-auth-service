package com.challazo.auth.auth;

import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.auth.dto.ChangePasswordRequest;
import com.challazo.auth.auth.dto.LoginRequest;
import com.challazo.auth.auth.dto.LoginResponse;
import com.challazo.auth.auth.dto.ProfileUpdateRequest;
import com.challazo.auth.common.MessageResponse;
import com.challazo.auth.security.CurrentUser;
import com.challazo.auth.user.UserMapper;
import com.challazo.auth.user.dto.UserResponse;

/**
 * Login and the signed-in user. The access token is in the body (send it as
 * "Authorization: Bearer ..."); the refresh token is an httpOnly cookie for /auth.
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService auth;
    private final AuthCookies cookies;
    private final UserMapper mapper;

    public AuthController(AuthService auth, AuthCookies cookies, UserMapper mapper) {
        this.auth = auth;
        this.cookies = cookies;
        this.mapper = mapper;
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        return withCookie(auth.login(request, userAgent));
    }

    /** New access token from the refresh cookie. The refresh token is rotated. */
    @PostMapping("/refresh")
    public ResponseEntity<LoginResponse> refresh(
            @CookieValue(value = AuthCookies.REFRESH_COOKIE, required = false) String refreshToken,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        return withCookie(auth.refresh(refreshToken, userAgent));
    }

    @PostMapping("/logout")
    public ResponseEntity<MessageResponse> logout(
            @CookieValue(value = AuthCookies.REFRESH_COOKIE, required = false) String refreshToken) {
        auth.logout(refreshToken);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.clear().toString())
                .body(new MessageResponse("Logged out successfully"));
    }

    @PostMapping("/change-password")
    public ResponseEntity<MessageResponse> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        auth.changePassword(CurrentUser.idOrNull(), request);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.clear().toString())
                .body(new MessageResponse("Password changed successfully. Please log in again."));
    }

    @GetMapping("/me")
    public UserResponse me() {
        return mapper.toResponse(auth.require(CurrentUser.idOrNull()));
    }

    @PatchMapping("/me")
    public UserResponse updateMe(@Valid @RequestBody ProfileUpdateRequest request) {
        return mapper.toResponse(auth.updateProfile(CurrentUser.idOrNull(), request));
    }

    ResponseEntity<LoginResponse> withCookie(AuthService.Session session) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.refresh(session.refreshToken()).toString())
                .body(session.body());
    }
}
