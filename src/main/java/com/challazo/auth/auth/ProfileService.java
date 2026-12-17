package com.challazo.auth.auth;

import java.time.Clock;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.auth.dto.Emails;
import com.challazo.auth.auth.dto.StaffProfileCompleteRequest;
import com.challazo.auth.auth.dto.StaffProfileStartRequest;
import com.challazo.auth.auth.dto.StudentProfileCompleteRequest;
import com.challazo.auth.auth.dto.StudentProfileStartResponse;
import com.challazo.auth.campus.Batch;
import com.challazo.auth.campus.BatchService;
import com.challazo.auth.campus.CollegeType;
import com.challazo.auth.campus.University;
import com.challazo.auth.campus.UniversityService;
import com.challazo.auth.catalog.CatalogIds;
import com.challazo.auth.common.AppException;
import com.challazo.auth.common.Phones;
import com.challazo.auth.otp.VerificationService;
import com.challazo.auth.otp.VerificationSession;
import com.challazo.auth.product.ProductCategory;
import com.challazo.auth.settings.RegistrationSettingsService;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * First-login profiles, as in challazo-backend:
 * <ul>
 *   <li>Students from the short sign-up: mobile, and for NIAT campus, batch and NIAT ID.</li>
 *   <li>Admin and custom-role staff made by the Super Admin: email OTP, mobile, employee ID.</li>
 * </ul>
 * The mobile number is stored without an OTP (phone OTP is not part of this service).
 */
@Service
@Transactional(noRollbackFor = AppException.class)
public class ProfileService {

    private final UserRepository users;
    private final VerificationService verification;
    private final RegistrationSettingsService settings;
    private final UniversityService universities;
    private final BatchService batches;
    private final Clock clock;

    public ProfileService(UserRepository users, VerificationService verification, RegistrationSettingsService settings,
            UniversityService universities, BatchService batches, Clock clock) {
        this.users = users;
        this.verification = verification;
        this.settings = settings;
        this.universities = universities;
        this.batches = batches;
        this.clock = clock;
    }

    // ----- Students ----------------------------------------------------------

    public StudentProfileStartResponse startStudent(UUID userId, String mobileNumber) {
        User user = requireStudentProfile(userId);
        String phone = Phones.tenDigits(mobileNumber, "mobile_number");
        assertPhoneFree(phone, userId, "MOBILE_TAKEN");
        UUID sessionId = verification.startProfileSession(VerificationSession.PURPOSE_STUDENT_PROFILE,
                UserRole.STUDENT.value(), userId, user.getEmail(), phone, true);
        return new StudentProfileStartResponse(sessionId.toString(), phone, false,
                user.getProduct() == null ? null : user.getProduct().getCategory());
    }

    public User completeStudent(UUID userId, StudentProfileCompleteRequest request) {
        User user = requireStudentProfile(userId);
        String phone = Phones.tenDigits(request.mobileNumber(), "mobile_number");
        VerificationSession session = verification.load(request.sessionId());
        VerificationService.assertPurpose(session, VerificationSession.PURPOSE_STUDENT_PROFILE);
        assertOwnSession(session, userId);
        if (!phone.equals(session.getPhone())) {
            throw new AppException(HttpStatus.FORBIDDEN, "IDENTIFIER_MISMATCH",
                    "Submitted mobile does not match the verified number");
        }
        assertPhoneFree(phone, userId, "MOBILE_TAKEN");

        if (user.getProduct() != null && user.getProduct().getCategory() == ProductCategory.NIAT) {
            applyNiatFields(user, request);
        }
        user.setMobileNo(phone);
        user.setPhoneVerified(false);
        user.setProfileCompleted(true);
        user = users.saveAndFlush(user);
        verification.delete(session);
        return user;
    }

    private void applyNiatFields(User user, StudentProfileCompleteRequest request) {
        String universityId = Emails.clean(request.universityId());
        String batchId = Emails.clean(request.batchId());
        String niatId = Emails.clean(request.niatId());
        if (universityId == null) {
            throw new AppException(HttpStatus.BAD_REQUEST, "CAMPUS_REQUIRED", "Select your campus");
        }
        if (batchId == null) {
            throw new AppException(HttpStatus.BAD_REQUEST, "BATCH_REQUIRED", "Select your batch");
        }
        if (niatId == null) {
            throw new AppException(HttpStatus.BAD_REQUEST, "NIAT_ID_REQUIRED", "NIAT ID is required");
        }
        University campus = universities.require(parseId(universityId, "UNKNOWN_UNIVERSITY", "University not found"));
        if (campus.getCollegeType() != CollegeType.NIAT) {
            throw new AppException(HttpStatus.BAD_REQUEST, "CAMPUS_NOT_NIAT", "Select a NIAT campus");
        }
        if (!campus.isActive()) {
            throw new AppException(HttpStatus.BAD_REQUEST, "UNIVERSITY_INACTIVE",
                    "This campus is no longer available. Select another one.");
        }
        Batch batch = batches.requireForUniversity(parseId(batchId, "UNKNOWN_BATCH", "Batch not found"), campus.getId());
        if (!batch.isActive()) {
            throw new AppException(HttpStatus.BAD_REQUEST, "BATCH_INACTIVE",
                    "This batch is no longer available. Select another one.");
        }
        users.findByNiatId(niatId).filter(other -> !other.getId().equals(user.getId())).ifPresent(other -> {
            throw new AppException(HttpStatus.CONFLICT, "NIAT_ID_TAKEN", "NIAT ID is already registered");
        });
        user.setUniversity(campus);
        user.setUniversityName(campus.getName());
        user.setUniversityLocation(campus.getLocation());
        user.setBatch(batch);
        user.setBatchName(batch.getName());
        user.setCollegeType(CollegeType.NIAT);
        user.setNiatId(niatId);
        user.setCollegeId(null);
    }

    private User requireStudentProfile(UUID userId) {
        User user = requireUser(userId);
        if (user.getRole() != UserRole.STUDENT) {
            throw new AppException(HttpStatus.FORBIDDEN, "PROFILE_NOT_REQUIRED",
                    "This account does not need a student profile");
        }
        assertNotComplete(user);
        return user;
    }

    // ----- Staff -------------------------------------------------------------

    /** Opens a session with the login email and the new mobile. Then send-otp / verify-otp. */
    public UUID startStaff(UUID userId, StaffProfileStartRequest request) {
        User user = requireStaffProfile(userId);
        String email = Emails.normalize(request.email());
        String phone = Phones.tenDigits(request.mobileNumber(), "mobile_number");
        if (!user.getEmail().equals(email)) {
            throw emailMismatch();
        }
        assertPhoneFree(phone, userId, "PHONE_TAKEN");
        return verification.startProfileSession(VerificationSession.PURPOSE_STAFF_PROFILE, user.getRole().value(),
                userId, email, phone, false);
    }

    public User completeStaff(UUID userId, StaffProfileCompleteRequest request) {
        User user = requireStaffProfile(userId);
        String email = Emails.normalize(request.email());
        String phone = Phones.tenDigits(request.mobileNumber(), "mobile_number");
        VerificationSession session = verification.load(request.sessionId());
        VerificationService.assertPurpose(session, VerificationSession.PURPOSE_STAFF_PROFILE);
        assertOwnSession(session, userId);
        boolean emailOn = settings.get().emailRequired(user.getRole());
        if (emailOn && !session.isEmailVerified()) {
            throw new AppException(HttpStatus.FORBIDDEN, "NOT_VERIFIED",
                    "Email must be verified before this profile can be saved");
        }
        if (!email.equals(session.getEmail()) || !phone.equals(session.getPhone())) {
            throw new AppException(HttpStatus.FORBIDDEN, "IDENTIFIER_MISMATCH",
                    "Submitted email or mobile does not match verified values");
        }
        if (!user.getEmail().equals(email)) {
            throw emailMismatch();
        }
        assertPhoneFree(phone, userId, "PHONE_TAKEN");
        String employeeId = request.employeeId().strip();
        users.findByEmployeeId(employeeId).filter(other -> !other.getId().equals(userId)).ifPresent(other -> {
            throw new AppException(HttpStatus.CONFLICT, "EMPLOYEE_ID_TAKEN", "Employee ID is already registered");
        });

        user.setMobileNo(phone);
        user.setEmployeeId(employeeId);
        user.setEmailVerifiedAt(emailOn ? clock.instant() : null);
        user.setPhoneVerified(false);
        user.setProfileCompleted(true);
        user = users.saveAndFlush(user);
        verification.delete(session);
        return user;
    }

    private User requireStaffProfile(UUID userId) {
        User user = requireUser(userId);
        if (user.getRole() != UserRole.ADMIN && user.getRole() != UserRole.CUSTOM) {
            throw new AppException(HttpStatus.FORBIDDEN, "PROFILE_NOT_REQUIRED",
                    "This account does not need profile setup");
        }
        assertNotComplete(user);
        return user;
    }

    // ----- Shared ------------------------------------------------------------

    private User requireUser(UUID userId) {
        return (userId == null ? java.util.Optional.<User>empty() : users.findById(userId)).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
    }

    private static void assertNotComplete(User user) {
        if (user.isProfileCompleted()) {
            throw new AppException(HttpStatus.CONFLICT, "PROFILE_ALREADY_COMPLETE", "Profile is already complete");
        }
    }

    private static void assertOwnSession(VerificationSession session, UUID userId) {
        if (!userId.equals(session.getUserId())) {
            throw new AppException(HttpStatus.FORBIDDEN, "SESSION_INVALID",
                    "This verification session belongs to another account");
        }
    }

    private void assertPhoneFree(String phone, UUID userId, String code) {
        if (verification.isPhoneTaken(phone, userId)) {
            throw new AppException(HttpStatus.CONFLICT, code, "An account with this mobile number already exists");
        }
    }

    private static AppException emailMismatch() {
        return new AppException(HttpStatus.FORBIDDEN, "EMAIL_MISMATCH",
                "Email must be the address this account signs in with");
    }

    /** Either ID form: Challazo's 32 hex characters (synced campuses and batches) or a UUID. */
    private static UUID parseId(String value, String code, String message) {
        return CatalogIds.tryParse(value).orElseThrow(() -> new AppException(HttpStatus.NOT_FOUND, code, message));
    }
}
