package com.challazo.auth.admin;

import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.challazo.auth.admin.dto.AdminOverviewResponse;
import com.challazo.auth.admin.dto.PaginatedUsersResponse;
import com.challazo.auth.auth.RefreshTokenRepository;
import com.challazo.auth.campus.University;
import com.challazo.auth.campus.UniversityRepository;
import com.challazo.auth.catalog.CatalogIds;
import com.challazo.auth.common.AppException;
import com.challazo.auth.common.Ist;
import com.challazo.auth.otp.VerificationSessionRepository;
import com.challazo.auth.product.Product;
import com.challazo.auth.product.ProductRepository;
import com.challazo.auth.user.ApprovalStatus;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserMapper;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;
import com.challazo.auth.user.dto.UserResponse;

/** Student and evaluator management for admins (challazo-backend's admin routes). */
@Service
@Transactional(readOnly = true)
public class AdminUserService {

    public static final int DEFAULT_PAGE_SIZE = 15;
    public static final int MAX_PAGE_SIZE = 100;
    private static final List<UserRole> LISTED_ROLES = List.of(UserRole.STUDENT, UserRole.EVALUATOR);
    /** Newest first; same time sorts by name. */
    private static final Comparator<User> NEWEST_FIRST = Comparator
            .comparing(User::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(u -> u.getName().toLowerCase(Locale.ROOT));

    private final UserRepository users;
    private final UniversityRepository universities;
    private final ProductRepository products;
    private final UserMapper mapper;
    private final RefreshTokenRepository refreshTokens;
    private final VerificationSessionRepository sessions;
    private final Clock clock;

    public AdminUserService(UserRepository users, UniversityRepository universities, ProductRepository products,
            UserMapper mapper, RefreshTokenRepository refreshTokens, VerificationSessionRepository sessions,
            Clock clock) {
        this.users = users;
        this.universities = universities;
        this.products = products;
        this.mapper = mapper;
        this.refreshTokens = refreshTokens;
        this.sessions = sessions;
        this.clock = clock;
    }

    /** Counts for the Overview cards and the newest 5 pending evaluators. */
    public AdminOverviewResponse overview() {
        long students = 0;
        long evaluators = 0;
        List<User> listed = users.findByRoleIn(LISTED_ROLES);
        for (User user : listed) {
            if (user.getRole() == UserRole.STUDENT) {
                students++;
            } else {
                evaluators++;
            }
        }
        List<User> pending = listed.stream()
                .filter(u -> u.getRole() == UserRole.EVALUATOR && u.getApprovalStatus() == ApprovalStatus.PENDING)
                .sorted(NEWEST_FIRST)
                .toList();
        return new AdminOverviewResponse(students + evaluators, students, evaluators, pending.size(),
                pending.stream().limit(5)
                        .map(u -> new AdminOverviewResponse.PendingEvaluator(u.getId(), u.getName(), u.getEmail()))
                        .toList());
    }

    /** Every student and evaluator (GET /admin/users without page). */
    public List<UserResponse> listAll() {
        return users.findByRoleIn(LISTED_ROLES).stream().sorted(NEWEST_FIRST).map(mapper::toResponse).toList();
    }

    public PaginatedUsersResponse page(int page, int pageSize, String role, String q, String universityId,
            String productId) {
        List<User> matching = matching(role, q, universityId, productId).users();
        int from = (int) Math.min((long) (page - 1) * pageSize, matching.size());
        int to = Math.min(from + pageSize, matching.size());
        return new PaginatedUsersResponse(matching.subList(from, to).stream().map(mapper::toResponse).toList(),
                matching.size(), page, pageSize);
    }

    public record CsvExport(String content, String filename) {
    }

    /** Every matching user as CSV. role defaults to student. */
    public CsvExport export(String role, String q, String universityId, String productId) {
        Matching matching = matching(role == null || role.isBlank() ? "student" : role, q, universityId, productId);
        String filename = "students-" + collegeSlug(matching.university()) + "-"
                + clock.instant().atZone(Ist.ZONE).format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")) + ".csv";
        return new CsvExport(UserCsv.write(matching.users().stream().map(mapper::toResponse).toList()), filename);
    }

    private record Matching(List<User> users, University university) {
    }

    private Matching matching(String role, String q, String universityId, String productId) {
        UserRole selected = null;
        if (role != null) {
            String cleaned = role.strip().toLowerCase(Locale.ROOT);
            if (!cleaned.equals("student") && !cleaned.equals("evaluator")) {
                throw badRequest("INVALID_ROLE", "role must be student or evaluator");
            }
            selected = UserRole.fromValue(cleaned);
        }
        University university = universityId == null ? null : universities.findById(
                filterId(universityId, "INVALID_UNIVERSITY_ID", "Invalid university id"))
                .orElseThrow(() -> badRequest("UNKNOWN_UNIVERSITY", "Unknown university"));
        Product product = productId == null ? null : products.findById(
                filterId(productId, "INVALID_PRODUCT_ID", "Invalid product id"))
                .orElseThrow(() -> badRequest("UNKNOWN_PRODUCT", "Unknown product"));
        String needle = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);

        List<User> found = (selected == null ? users.findByRoleIn(LISTED_ROLES) : users.findByRole(selected)).stream()
                .filter(u -> university == null
                        || (u.getUniversity() != null && u.getUniversity().getId().equals(university.getId())))
                .filter(u -> product == null
                        || (u.getProduct() != null && u.getProduct().getId().equals(product.getId())))
                .filter(u -> needle.isEmpty() || UserQuery.matches(u, needle))
                .sorted(NEWEST_FIRST)
                .toList();
        return new Matching(found, university);
    }

    static String collegeSlug(University university) {
        if (university == null) {
            return "all";
        }
        String label = university.getDisplayLabel() == null ? university.getName() : university.getDisplayLabel();
        String slug = label.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return slug.isEmpty() ? "all" : slug;
    }

    // ----- One user ------------------------------------------------------------

    public UserResponse get(UUID userId) {
        return mapper.toResponse(require(userId));
    }

    /** Sets the display name: first word to first_name, the rest to last_name. */
    @Transactional
    public UserResponse updateName(UUID userId, String name) {
        User user = require(userId);
        if (name != null) {
            String[] parts = name.strip().split("\\s+", 2);
            user.setFirstName(parts[0]);
            user.setLastName(parts.length > 1 ? parts[1] : "");
            users.saveAndFlush(user);
        }
        return mapper.toResponse(user);
    }

    /**
     * Deletes a student with their refresh tokens and sign-up / profile sessions, so nothing left
     * behind can refresh, log in or finish a sign-up for them. 404 USER_NOT_FOUND, 409 NOT_A_STUDENT.
     */
    @Transactional
    public void deleteStudent(UUID userId) {
        User user = require(userId);
        if (user.getRole() != UserRole.STUDENT) {
            throw new AppException(HttpStatus.CONFLICT, "NOT_A_STUDENT",
                    "Only a student can be deleted from Student Management");
        }
        refreshTokens.deleteAllForUser(user.getId());
        sessions.deleteForUser(user.getId(), user.getEmail());
        users.delete(user);
        users.flush();
    }

    private User require(UUID userId) {
        return users.findById(userId).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
    }

    // ----- Evaluators ----------------------------------------------------------

    public List<UserResponse> evaluators(String approvalStatus) {
        List<User> found;
        if (approvalStatus == null || approvalStatus.isBlank()) {
            found = users.findByRole(UserRole.EVALUATOR);
        } else {
            String cleaned = approvalStatus.strip().toLowerCase(Locale.ROOT);
            ApprovalStatus status = switch (cleaned) {
                case "pending" -> ApprovalStatus.PENDING;
                case "approved" -> ApprovalStatus.APPROVED;
                default -> throw badRequest("INVALID_APPROVAL_STATUS", "approval_status must be pending or approved");
            };
            found = users.findByRoleAndApprovalStatus(UserRole.EVALUATOR, status);
        }
        return found.stream().sorted(NEWEST_FIRST).map(mapper::toResponse).toList();
    }

    public UserResponse evaluator(UUID userId) {
        return mapper.toResponse(requireEvaluator(userId));
    }

    @Transactional
    public UserResponse approve(UUID userId) {
        User user = require(userId);
        if (user.getRole() != UserRole.EVALUATOR) {
            throw badRequest("NOT_AN_EVALUATOR", "User is not an evaluator");
        }
        if (user.getApprovalStatus() == ApprovalStatus.APPROVED) {
            throw new AppException(HttpStatus.CONFLICT, "ALREADY_APPROVED", "Evaluator is already approved");
        }
        user.setApprovalStatus(ApprovalStatus.APPROVED);
        return mapper.toResponse(users.saveAndFlush(user));
    }

    @Transactional
    public void deleteEvaluator(UUID userId) {
        User user = users.findById(userId).orElseThrow(AdminUserService::evaluatorNotFound);
        if (user.getRole() != UserRole.EVALUATOR) {
            throw new AppException(HttpStatus.CONFLICT, "NOT_AN_EVALUATOR",
                    "Only an evaluator can be deleted from Evaluator Management");
        }
        users.delete(user);
    }

    private User requireEvaluator(UUID userId) {
        return users.findById(userId).filter(u -> u.getRole() == UserRole.EVALUATOR)
                .orElseThrow(AdminUserService::evaluatorNotFound);
    }

    private static AppException evaluatorNotFound() {
        return new AppException(HttpStatus.NOT_FOUND, "EVALUATOR_NOT_FOUND", "Evaluator not found");
    }

    /** Either ID form: Challazo's 32 hex characters (synced catalog) or a UUID. */
    private static UUID filterId(String value, String code, String message) {
        return CatalogIds.tryParse(value).orElseThrow(() -> badRequest(code, message));
    }

    private static AppException badRequest(String code, String message) {
        return new AppException(HttpStatus.BAD_REQUEST, code, message);
    }
}
