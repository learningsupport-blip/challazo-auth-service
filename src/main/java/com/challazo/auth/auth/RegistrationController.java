package com.challazo.auth.auth;

import java.util.List;

import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.auth.dto.EmailSendOtpRequest;
import com.challazo.auth.auth.dto.EmailVerifyOtpRequest;
import com.challazo.auth.auth.dto.EvaluatorRegisterCompleteRequest;
import com.challazo.auth.auth.dto.LoginResponse;
import com.challazo.auth.auth.dto.RegisterCompleteRequest;
import com.challazo.auth.auth.dto.RegisterStartRequest;
import com.challazo.auth.auth.dto.RegisterStartResponse;
import com.challazo.auth.auth.dto.VerificationDue;
import com.challazo.auth.auth.dto.VerificationOkResponse;
import com.challazo.auth.otp.VerificationService;
import com.challazo.auth.settings.RegistrationSettingsService;
import com.challazo.auth.settings.dto.PublicRegistrationConfigResponse;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserMapper;

/** Public sign-up endpoints: session, email OTP, and account creation. */
@RestController
@RequestMapping("/auth")
public class RegistrationController {

    private final VerificationService verification;
    private final RegistrationService registration;
    private final RegistrationSettingsService settings;
    private final AuthService auth;
    private final AuthCookies cookies;

    public RegistrationController(VerificationService verification, RegistrationService registration,
            RegistrationSettingsService settings, AuthService auth, AuthCookies cookies) {
        this.verification = verification;
        this.registration = registration;
        this.settings = settings;
        this.auth = auth;
        this.cookies = cookies;
    }

    @GetMapping("/registration-config")
    public PublicRegistrationConfigResponse registrationConfig() {
        return settings.publicConfig();
    }

    @PostMapping("/register/start")
    public RegisterStartResponse start(@Valid @RequestBody RegisterStartRequest request) {
        return new RegisterStartResponse(verification.start(request).toString());
    }

    @PostMapping("/email/send-otp")
    public VerificationOkResponse sendEmailOtp(@Valid @RequestBody EmailSendOtpRequest request) {
        verification.sendEmailOtp(request);
        return new VerificationOkResponse(false, false, "Verification code sent");
    }

    @PostMapping("/email/verify-otp")
    public VerificationOkResponse verifyEmailOtp(@Valid @RequestBody EmailVerifyOtpRequest request) {
        verification.verifyEmailOtp(request);
        return new VerificationOkResponse(true, false, "Email verified");
    }

    /** Creates the student and signs them in (access token in the body, refresh cookie). */
    @PostMapping("/register/complete")
    public ResponseEntity<LoginResponse> complete(@Valid @RequestBody RegisterCompleteRequest request,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        User user = registration.completeStudent(request);
        AuthService.Session session = auth.newSession(user, userAgent, "Registration successful");
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.refresh(session.refreshToken()).toString())
                .body(session.body());
    }

    /** No tokens: the evaluator can sign in once an admin approves the account. */
    @PostMapping("/register/evaluator/complete")
    public LoginResponse completeEvaluator(@Valid @RequestBody EvaluatorRegisterCompleteRequest request) {
        User user = registration.completeEvaluator(request);
        return new LoginResponse(user.getId().toString(), user.getEmail(), user.getName(), user.getRole(),
                UserMapper.approvalStatus(user), null, null, List.of(), true, VerificationDue.NONE,
                "Evaluator registration submitted. Your account is pending admin approval.", null, null, null);
    }
}
