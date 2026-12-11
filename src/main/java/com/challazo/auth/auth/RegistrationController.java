package com.challazo.auth.auth;

import java.util.List;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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

    public RegistrationController(VerificationService verification, RegistrationService registration,
            RegistrationSettingsService settings) {
        this.verification = verification;
        this.registration = registration;
        this.settings = settings;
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

    @PostMapping("/register/complete")
    public LoginResponse complete(@Valid @RequestBody RegisterCompleteRequest request) {
        User user = registration.completeStudent(request);
        return new LoginResponse(user.getId().toString(), user.getEmail(), user.getName(), user.getRole(),
                UserMapper.approvalStatus(user), null, null, List.of(), false, VerificationDue.NONE,
                "Registration successful", null, null, null);
    }

    @PostMapping("/register/evaluator/complete")
    public LoginResponse completeEvaluator(@Valid @RequestBody EvaluatorRegisterCompleteRequest request) {
        User user = registration.completeEvaluator(request);
        return new LoginResponse(user.getId().toString(), user.getEmail(), user.getName(), user.getRole(),
                UserMapper.approvalStatus(user), null, null, List.of(), true, VerificationDue.NONE,
                "Evaluator registration submitted. Your account is pending admin approval.", null, null, null);
    }
}
