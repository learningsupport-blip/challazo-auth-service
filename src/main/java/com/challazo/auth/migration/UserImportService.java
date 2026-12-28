package com.challazo.auth.migration;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.challazo.auth.access.Role;
import com.challazo.auth.access.RoleRepository;
import com.challazo.auth.auth.dto.Emails;
import com.challazo.auth.campus.Batch;
import com.challazo.auth.campus.BatchRepository;
import com.challazo.auth.campus.University;
import com.challazo.auth.campus.UniversityRepository;
import com.challazo.auth.catalog.CatalogIds;
import com.challazo.auth.common.Ist;
import com.challazo.auth.internal.dto.ImportedUser;
import com.challazo.auth.internal.dto.UserImportResponse;
import com.challazo.auth.internal.dto.UserImportResponse.Problem;
import com.challazo.auth.product.Product;
import com.challazo.auth.product.ProductCategory;
import com.challazo.auth.product.ProductRepository;
import com.challazo.auth.security.FirebaseScrypt;
import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * Imports Challazo's users from Firebase (POST /internal/users/import).
 *
 * <ul>
 *   <li>Each user is saved in a transaction of its own, so one bad row doesn't undo the rest.</li>
 *   <li>Safe to run again: a user is found by legacy_uid, then by email, and updated.</li>
 *   <li>A user this service already had (not made by an import, such as the Super Admin) is only
 *       linked: legacy_uid is set, their password and profile stay, and their role changes only to
 *       super_admin. Reported as matched_existing.</li>
 *   <li>On update, a field the import leaves empty keeps its value. A BCrypt password (the user
 *       has logged in here since) is never replaced by the Firebase hash.</li>
 *   <li>Products, campuses and batches must already exist (catalog sync first); a missing one
 *       skips the user.</li>
 * </ul>
 * Password hashes are never logged or returned.
 */
@Service
public class UserImportService {

    private static final Logger log = LoggerFactory.getLogger(UserImportService.class);
    private static final Pattern TEN_DIGITS = Pattern.compile("[0-9]{10}");
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");

    private final UserRepository users;
    private final RoleRepository roles;
    private final ProductRepository products;
    private final UniversityRepository universities;
    private final BatchRepository batches;
    private final TransactionTemplate perUser;
    private final Clock clock;

    public UserImportService(UserRepository users, RoleRepository roles, ProductRepository products,
            UniversityRepository universities, BatchRepository batches, PlatformTransactionManager transactionManager,
            Clock clock) {
        this.users = users;
        this.roles = roles;
        this.products = products;
        this.universities = universities;
        this.batches = batches;
        this.perUser = new TransactionTemplate(transactionManager);
        this.perUser.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    enum Result {
        CREATED("created"), UPDATED("updated"), MATCHED_EXISTING("matched_existing"), SKIPPED("skipped");

        final String value;

        Result(String value) {
            this.value = value;
        }
    }

    /** Thrown inside a user's transaction to skip that user. */
    static final class Skip extends RuntimeException {
        Skip(String reason) {
            super(reason, null, false, false);
        }
    }

    private record Outcome(Result result, List<String> notes) {
    }

    public UserImportResponse importUsers(List<ImportedUser> batch) {
        int created = 0;
        int updated = 0;
        int matched = 0;
        int skipped = 0;
        List<Problem> problems = new ArrayList<>();
        for (ImportedUser in : batch) {
            Outcome outcome = importOne(in);
            switch (outcome.result()) {
                case CREATED -> created++;
                case UPDATED -> updated++;
                case MATCHED_EXISTING -> matched++;
                case SKIPPED -> skipped++;
            }
            if (!outcome.notes().isEmpty()) {
                problems.add(new Problem(Emails.clean(in.legacyUid()), Emails.normalize(in.email()),
                        outcome.result().value, String.join("; ", outcome.notes())));
            }
        }
        log.info("User import: {} users, {} created, {} updated, {} matched existing, {} skipped",
                batch.size(), created, updated, matched, skipped);
        return new UserImportResponse(batch.size(), created, updated, matched, skipped, problems);
    }

    private Outcome importOne(ImportedUser in) {
        List<String> notes = new ArrayList<>();
        try {
            Result result = perUser.execute(status -> {
                notes.clear();
                return save(in, notes);
            });
            return new Outcome(result, notes);
        } catch (Skip e) {
            return new Outcome(Result.SKIPPED, List.of(e.getMessage()));
        } catch (DataIntegrityViolationException e) {
            // Only the constraint's name: the database's message can contain the whole row, hashes included.
            String constraint = e.getCause() instanceof ConstraintViolationException c && c.getConstraintName() != null
                    ? c.getConstraintName() : "unknown";
            log.warn("User import: legacy_uid {} rejected by the database (constraint {})",
                    Emails.clean(in.legacyUid()), constraint);
            return new Outcome(Result.SKIPPED, List.of("rejected by the database (constraint " + constraint + ")"));
        } catch (RuntimeException e) {
            // The type only: messages from the persistence layer can carry row data.
            log.error("User import: legacy_uid {} failed ({})", Emails.clean(in.legacyUid()), e.getClass().getName());
            return new Outcome(Result.SKIPPED, List.of("unexpected error (" + e.getClass().getSimpleName() + ")"));
        }
    }

    // ----- One user, inside its transaction -------------------------------------

    private Result save(ImportedUser in, List<String> notes) {
        String legacyUid = Emails.clean(in.legacyUid());
        if (legacyUid == null) {
            throw new Skip("legacy_uid is required");
        }
        if (legacyUid.length() > 128) {
            throw new Skip("legacy_uid is longer than 128 characters");
        }
        String email = Emails.normalize(in.email());
        if (email == null) {
            throw new Skip("email is required");
        }
        if (email.length() > 320 || email.indexOf('@') < 1 || email.indexOf('@') == email.length() - 1) {
            throw new Skip("email is not valid");
        }
        String firstName = Emails.clean(in.firstName());
        String lastName = Emails.clean(in.lastName());
        checkLength(firstName, 50, "first_name");
        checkLength(lastName, 50, "last_name");
        String niatId = Emails.clean(in.niatId());
        checkLength(niatId, 100, "niat_id");
        String employeeId = Emails.clean(in.employeeId());
        checkLength(employeeId, 50, "employee_id");

        RoleChoice role = role(in);
        Product product = catalogId(in.productId(), "product_id", products::findById);
        University university = catalogId(in.universityId(), "university_id", universities::findById);
        Batch batch = catalogId(in.batchId(), "batch_id", batches::findById);
        if (batch != null) {
            if (university == null) {
                university = batch.getUniversity();
            } else if (!batch.getUniversity().getId().equals(university.getId())) {
                throw new Skip("batch_id " + Emails.clean(in.batchId()) + " is not a batch of university_id "
                        + Emails.clean(in.universityId()));
            }
        }

        Optional<User> byUid = users.findByLegacyUid(legacyUid);
        Optional<User> byEmail = users.findByEmail(email);
        User target;
        if (byUid.isPresent()) {
            target = byUid.get();
            if (byEmail.isPresent() && !byEmail.get().getId().equals(target.getId())) {
                throw new Skip("email " + email + " is already used by another user");
            }
        } else if (byEmail.isPresent()) {
            target = byEmail.get();
            if (target.getLegacyUid() != null) {
                throw new Skip("email " + email + " already belongs to another legacy_uid");
            }
        } else {
            target = null;
        }

        if (target != null && !target.isImportedFromFirebase()) {
            return linkExisting(target, legacyUid, role, in, notes);
        }

        boolean creating = target == null;
        User user = creating ? new User(email, null, firstName == null ? "" : firstName, lastName, role.role()) : target;
        user.setLegacyUid(legacyUid);
        user.setImportedFromFirebase(true);
        user.setEmail(email);
        if (!creating) {
            if (firstName != null) {
                user.setFirstName(firstName);
            }
            if (lastName != null) {
                user.setLastName(lastName);
            }
        }
        if (creating || role.given()) {
            user.setRole(role.role());
            user.setCustomRoleId(role.customRoleId());
        }
        applyApproval(user, in, creating, notes);
        if (in.isActive() != null) {
            user.setActive(in.isActive());
        }
        if (product != null) {
            user.setProduct(product);
            user.setNxtwaveStudent(product.getCategory() != ProductCategory.GENERAL);
        }
        if (university != null) {
            user.setUniversity(university);
            user.setUniversityName(university.getName());
            user.setUniversityLocation(university.getLocation());
            user.setCollegeType(university.getCollegeType());
        }
        if (batch != null) {
            user.setBatch(batch);
            user.setBatchName(batch.getName());
        }
        if (niatId != null) {
            Optional<User> holder = users.findByNiatId(niatId);
            if (holder.isPresent() && !holder.get().getId().equals(user.getId())) {
                notes.add("niat_id " + niatId + " belongs to another user; saved without a NIAT ID");
            } else {
                user.setNiatId(niatId);
            }
        }
        if (employeeId != null) {
            Optional<User> holder = users.findByEmployeeId(employeeId);
            if (holder.isPresent() && !holder.get().getId().equals(user.getId())) {
                notes.add("employee_id " + employeeId + " belongs to another user; saved without an employee ID");
            } else {
                user.setEmployeeId(employeeId);
            }
        }
        applyMobile(user, in.mobileNumber(), notes);
        if (in.phoneVerified() != null) {
            user.setPhoneVerified(in.phoneVerified());
        }
        if (in.profileCompleted() != null) {
            user.setProfileCompleted(in.profileCompleted());
        } else if (creating) {
            // Only a login, no profile data: a student who completes the profile at first login.
            user.setProfileCompleted(!loginOnly(in));
        }
        // Super Admins and evaluators have no profile setup here, so they always count as complete.
        if ((user.getRole() == UserRole.SUPER_ADMIN || user.getRole() == UserRole.EVALUATOR)
                && !user.isProfileCompleted()) {
            if (Boolean.FALSE.equals(in.profileCompleted())) {
                notes.add("profile_completed false ignored: " + user.getRole().value()
                        + " accounts have no profile setup, so they count as complete");
            }
            user.setProfileCompleted(true);
        }
        applyPassword(user, in, notes);
        if (creating) {
            user.setEmailVerifiedAt(clock.instant());
        }
        user = users.saveAndFlush(user);
        applyCreatedAt(user, in.createdAt(), notes);
        return creating ? Result.CREATED : Result.UPDATED;
    }

    /** A user this service already had: link them, keep their password, profile and (mostly) role. */
    private Result linkExisting(User user, String legacyUid, RoleChoice role, ImportedUser in, List<String> notes) {
        user.setLegacyUid(legacyUid);
        String what = "matched an existing user of this service; set legacy_uid, kept their password, role and profile";
        if (role.role() == UserRole.SUPER_ADMIN && user.getRole() != UserRole.SUPER_ADMIN) {
            user.setRole(UserRole.SUPER_ADMIN);
            user.setCustomRoleId(null);
            user.setApprovalStatus(null);
            what = "matched an existing user of this service; set legacy_uid, kept their password and profile, "
                    + "made them super_admin";
        }
        if (user.getPasswordHash() == null && !user.hasFirebasePassword()) {
            applyPassword(user, in, notes);
        }
        notes.add(0, what);
        users.saveAndFlush(user);
        return Result.MATCHED_EXISTING;
    }

    private record RoleChoice(UserRole role, String customRoleId, boolean given) {
    }

    /** Built-in roles by value; staff roles by the role's key or name (roles table). Empty: student. */
    private RoleChoice role(ImportedUser in) {
        String raw = Emails.clean(in.role());
        String customRoleId = Emails.clean(in.customRoleId());
        if (raw == null) {
            if (customRoleId == null) {
                return new RoleChoice(UserRole.STUDENT, null, false);
            }
            raw = UserRole.CUSTOM.value();
        }
        String value = raw.toLowerCase(Locale.ROOT);
        switch (value) {
            case "student":
                return new RoleChoice(UserRole.STUDENT, null, true);
            case "evaluator":
                return new RoleChoice(UserRole.EVALUATOR, null, true);
            case "admin":
                return new RoleChoice(UserRole.ADMIN, null, true);
            case "super_admin":
                return new RoleChoice(UserRole.SUPER_ADMIN, null, true);
            case "custom":
                if (customRoleId == null) {
                    throw new Skip("role custom needs custom_role_id");
                }
                return staffRole(customRoleId);
            default:
                return staffRole(raw);
        }
    }

    private RoleChoice staffRole(String keyOrName) {
        Role match = roles.findAll().stream()
                .filter(r -> r.getId().equalsIgnoreCase(keyOrName) || r.getName().equalsIgnoreCase(keyOrName))
                .findFirst()
                .orElseThrow(() -> new Skip("unknown role: " + keyOrName));
        if (Role.ADMIN_ID.equals(match.getId())) {
            return new RoleChoice(UserRole.ADMIN, null, true);
        }
        if (UserRole.STUDENT.value().equals(match.getId())) {
            return new RoleChoice(UserRole.STUDENT, null, true);
        }
        return new RoleChoice(UserRole.CUSTOM, match.getId(), true);
    }

    private <T> T catalogId(String raw, String field, java.util.function.Function<UUID, Optional<T>> find) {
        String value = Emails.clean(raw);
        if (value == null) {
            return null;
        }
        UUID id = CatalogIds.tryParse(value).orElseThrow(() -> new Skip(field + " " + value + " is not a valid ID"));
        return find.apply(id).orElseThrow(() -> new Skip(field + " " + value + " not found (run the catalog sync first)"));
    }

    private static boolean loginOnly(ImportedUser in) {
        return Emails.clean(in.role()) == null && Emails.clean(in.customRoleId()) == null
                && Emails.clean(in.productId()) == null && Emails.clean(in.universityId()) == null
                && Emails.clean(in.batchId()) == null;
    }

    private static void applyApproval(User user, ImportedUser in, boolean creating, List<String> notes) {
        if (user.getRole().isStaff()) {
            user.setApprovalStatus(null);
            return;
        }
        String raw = Emails.clean(in.approvalStatus());
        if (raw != null) {
            switch (raw.toLowerCase(Locale.ROOT)) {
                case "approved" -> {
                    user.setApprovalStatus(ApprovalStatus.APPROVED);
                    return;
                }
                case "pending" -> {
                    user.setApprovalStatus(ApprovalStatus.PENDING);
                    return;
                }
                default -> notes.add("approval_status " + raw + " is not pending or approved; used the default");
            }
        }
        if (creating || user.getApprovalStatus() == null) {
            user.setApprovalStatus(user.getRole() == UserRole.EVALUATOR ? ApprovalStatus.PENDING : ApprovalStatus.APPROVED);
        }
    }

    /** +91 is removed; anything but 10 digits left, or a number another user has, is not saved. */
    private void applyMobile(User user, String raw, List<String> notes) {
        String value = Emails.clean(raw);
        if (value == null) {
            return;
        }
        String number = value.startsWith("+91") ? value.substring(3) : value;
        if (!TEN_DIGITS.matcher(number).matches()) {
            notes.add("mobile_number " + value + " is not 10 digits after removing +91; saved without a mobile number");
            return;
        }
        boolean taken = users.findByMobileNo(number).filter(u -> !u.getId().equals(user.getId())).isPresent()
                || users.findByMobileNo("+91" + number).filter(u -> !u.getId().equals(user.getId())).isPresent();
        if (taken) {
            notes.add("mobile_number " + number + " belongs to another user; saved without a mobile number");
            return;
        }
        user.setMobileNo(number);
    }

    /**
     * The Firebase hash and salt, unless the user already has a BCrypt password. Without a usable
     * hash the user has no password and can't log in until one is set.
     */
    private static void applyPassword(User user, ImportedUser in, List<String> notes) {
        if (user.getPasswordHash() != null) {
            return;
        }
        String hash = Emails.clean(in.firebasePasswordHash());
        String salt = Emails.clean(in.firebaseSalt());
        if (hash == null && salt == null) {
            if (!user.hasFirebasePassword()) {
                notes.add("no password hash; imported without a password (can't log in until a password is set)");
            }
            return;
        }
        if (hash == null || salt == null || FirebaseScrypt.decode(hash).isEmpty() || FirebaseScrypt.decode(salt).isEmpty()
                || hash.length() > 255 || salt.length() > 255) {
            notes.add(user.hasFirebasePassword()
                    ? "firebase_password_hash or firebase_salt is missing or not base64; kept the earlier one"
                    : "firebase_password_hash or firebase_salt is missing or not base64; imported without a password");
            return;
        }
        user.setFirebasePassword(hash, salt);
    }

    private void applyCreatedAt(User user, String raw, List<String> notes) {
        String value = Emails.clean(raw);
        if (value == null) {
            return;
        }
        Optional<Instant> createdAt = parseInstant(value);
        if (createdAt.isEmpty()) {
            notes.add("created_at " + value + " is not a date and time; kept the import time");
            return;
        }
        users.setCreatedAt(user.getId(), createdAt.get());
    }

    /** ISO-8601 with an offset or Z, without one (India time), or epoch seconds or milliseconds. */
    static Optional<Instant> parseInstant(String value) {
        if (DIGITS.matcher(value).matches()) {
            long n = Long.parseLong(value);
            return Optional.of(n > 100_000_000_000L ? Instant.ofEpochMilli(n) : Instant.ofEpochSecond(n));
        }
        try {
            return Optional.of(OffsetDateTime.parse(value).toInstant());
        } catch (DateTimeParseException e) {
            // try the next form
        }
        try {
            return Optional.of(LocalDateTime.parse(value).atZone(Ist.ZONE).toInstant());
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static void checkLength(String value, int max, String field) {
        if (value != null && value.length() > max) {
            throw new Skip(field + " is longer than " + max + " characters");
        }
    }
}
