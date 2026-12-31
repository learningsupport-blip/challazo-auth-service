package com.challazo.auth.auth;

import java.time.Clock;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.auth.dto.Emails;
import com.challazo.auth.auth.dto.EvaluatorRegisterCompleteRequest;
import com.challazo.auth.auth.dto.RegisterCompleteRequest;
import com.challazo.auth.common.AppException;
import com.challazo.auth.common.Phones;
import com.challazo.auth.otp.VerificationService;
import com.challazo.auth.otp.VerificationSession;
import com.challazo.auth.product.Product;
import com.challazo.auth.product.ProductService;
import com.challazo.auth.settings.RegistrationSettingsService;
import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/** Creates student and evaluator accounts from a verified sign-up session. */
@Service
@Transactional(noRollbackFor = AppException.class)
public class RegistrationService {

    private final VerificationService verification;
    private final UserRepository users;
    private final ProductService products;
    private final RegistrationSettingsService settings;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public RegistrationService(VerificationService verification, UserRepository users, ProductService products,
            RegistrationSettingsService settings, PasswordEncoder passwordEncoder, Clock clock) {
        this.verification = verification;
        this.users = users;
        this.products = products;
        this.settings = settings;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /**
     * Student sign-up (V2 short form). The email OTP is required while the student email switch
     * is on; with it off the email is not checked against the session and is saved unverified.
     * The student is approved but must complete their profile (mobile and, for NIAT, campus
     * details) first.
     */
    public User completeStudent(RegisterCompleteRequest request) {
        if (!request.longFormFieldsSent().isEmpty()) {
            throw AppException.validation("These fields are not part of the short sign-up form; send them "
                    + "on profile completion instead: " + String.join(", ", request.longFormFieldsSent()));
        }
        String email = Emails.normalize(request.email());
        VerificationSession session = verification.load(request.sessionId());
        VerificationService.assertPurpose(session, VerificationSession.PURPOSE_REGISTER);
        VerificationService.assertRole(session, UserRole.STUDENT.value());

        boolean emailOn = settings.get().emailRequired(UserRole.STUDENT);
        if (emailOn) {
            if (!session.isEmailVerified()) {
                throw new AppException(HttpStatus.FORBIDDEN, "NOT_VERIFIED",
                        "Verify your email with the OTP before signing up");
            }
            if (session.getEmail() == null || !session.getEmail().equals(email)) {
                throw new AppException(HttpStatus.FORBIDDEN, "EMAIL_MISMATCH",
                        "Email does not match the verified email");
            }
        }
        verification.assertIdentifiersAvailable(email, null);

        Product product = Boolean.TRUE.equals(request.isNxtwaveStudent())
                ? products.requireSignupProduct(request.productId())
                : products.requireGeneralProduct();

        User user = new User(email, passwordEncoder.encode(request.password()),
                request.firstName().strip(), request.lastName().strip(), UserRole.STUDENT);
        user.setApprovalStatus(ApprovalStatus.APPROVED);
        if (emailOn) {
            user.setEmailVerifiedAt(clock.instant());
        }
        user.setNxtwaveStudent(request.isNxtwaveStudent());
        user.setProduct(product);
        user.setProfileCompleted(false);
        user = users.saveAndFlush(user);
        verification.delete(session);
        return user;
    }

    /** Evaluator sign-up. The account waits for an admin to approve it. */
    public User completeEvaluator(EvaluatorRegisterCompleteRequest request) {
        String email = Emails.normalize(request.email());
        String phone = Phones.tenDigits(request.mobileNumber(), "mobile_number");
        VerificationSession session = verification.load(request.sessionId());
        VerificationService.assertPurpose(session, VerificationSession.PURPOSE_REGISTER);
        VerificationService.assertRole(session, UserRole.EVALUATOR.value());

        boolean emailOn = settings.get().emailRequired(UserRole.EVALUATOR);
        if (emailOn) {
            if (!session.isEmailVerified()) {
                throw new AppException(HttpStatus.FORBIDDEN, "NOT_VERIFIED",
                        "Email must be verified before registration");
            }
            if (!email.equals(session.getEmail())) {
                throw new AppException(HttpStatus.FORBIDDEN, "IDENTIFIER_MISMATCH",
                        "Submitted email or mobile does not match verified values");
            }
        }
        verification.assertIdentifiersAvailable(email, phone);
        String employeeId = request.employeeId().strip();
        if (users.findByEmployeeId(employeeId).isPresent()) {
            throw new AppException(HttpStatus.CONFLICT, "EMPLOYEE_ID_TAKEN", "Employee ID is already registered");
        }

        User user = new User(email, passwordEncoder.encode(request.password()),
                request.firstName().strip(), request.lastName().strip(), UserRole.EVALUATOR);
        user.setApprovalStatus(ApprovalStatus.PENDING);
        user.setEmployeeId(employeeId);
        user.setMobileNo(phone);
        if (emailOn) {
            user.setEmailVerifiedAt(clock.instant());
        }
        user = users.saveAndFlush(user);
        verification.delete(session);
        return user;
    }
}
