package com.challazo.auth.auth;

import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.auth.dto.LoginResponse;
import com.challazo.auth.auth.dto.ProfileCompleteResponse;
import com.challazo.auth.auth.dto.SessionIdResponse;
import com.challazo.auth.auth.dto.StaffProfileCompleteRequest;
import com.challazo.auth.auth.dto.StaffProfileCompleteResponse;
import com.challazo.auth.auth.dto.StaffProfileStartRequest;
import com.challazo.auth.auth.dto.StudentProfileCompleteRequest;
import com.challazo.auth.auth.dto.StudentProfileStartRequest;
import com.challazo.auth.auth.dto.StudentProfileStartResponse;
import com.challazo.auth.security.CurrentUser;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserMapper;

/**
 * First-login profile screens. They work while profile_completed is false; each complete
 * returns new tokens (profile_completed true) and a new refresh cookie.
 */
@RestController
@RequestMapping("/auth")
public class ProfileController {

    private final ProfileService profiles;
    private final AuthService auth;
    private final AuthCookies cookies;
    private final UserMapper mapper;

    public ProfileController(ProfileService profiles, AuthService auth, AuthCookies cookies, UserMapper mapper) {
        this.profiles = profiles;
        this.auth = auth;
        this.cookies = cookies;
        this.mapper = mapper;
    }

    @PostMapping("/student-profile/start")
    public StudentProfileStartResponse startStudent(@Valid @RequestBody StudentProfileStartRequest request) {
        return profiles.startStudent(CurrentUser.idOrNull(), request.mobileNumber());
    }

    @PostMapping("/student-profile/complete")
    public ResponseEntity<ProfileCompleteResponse> completeStudent(
            @Valid @RequestBody StudentProfileCompleteRequest request,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        User user = profiles.completeStudent(CurrentUser.idOrNull(), request);
        AuthService.Session session = auth.newSession(user, userAgent, null);
        LoginResponse body = session.body();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.refresh(session.refreshToken()).toString())
                .body(new ProfileCompleteResponse(mapper.toResponse(user), body.accessToken(), body.tokenType(),
                        body.expiresIn()));
    }

    @PostMapping("/profile/start")
    public SessionIdResponse startStaff(@Valid @RequestBody StaffProfileStartRequest request) {
        UUID sessionId = profiles.startStaff(CurrentUser.idOrNull(), request);
        return new SessionIdResponse(sessionId.toString());
    }

    @PostMapping("/profile/complete")
    public ResponseEntity<StaffProfileCompleteResponse> completeStaff(
            @Valid @RequestBody StaffProfileCompleteRequest request,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        User user = profiles.completeStaff(CurrentUser.idOrNull(), request);
        AuthService.Session session = auth.newSession(user, userAgent, null);
        LoginResponse body = session.body();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.refresh(session.refreshToken()).toString())
                .body(new StaffProfileCompleteResponse("Profile completed. You can use the screens for your role.",
                        true, user.getEmail(), user.getMobileNo(), user.getEmployeeId(), user.isEmailVerified(),
                        user.isPhoneVerified(), body.accessToken(), body.tokenType(), body.expiresIn()));
    }
}
