package com.challazo.auth.admin;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.challazo.auth.access.StaffSettings;
import com.challazo.auth.admin.dto.AdminOverviewResponse;
import com.challazo.auth.admin.dto.UserUpdateRequest;
import com.challazo.auth.common.MessageResponse;
import com.challazo.auth.security.Permissions;
import com.challazo.auth.user.dto.UserResponse;

/**
 * Student and evaluator management. Permissions as in challazo-backend: overview may also
 * read the user and evaluator lists; deleting a student or evaluator is Super Admin only.
 * With STAFF_MANAGED_EXTERNALLY=true evaluator approve and delete return 409 STAFF_MANAGED_EXTERNALLY.
 */
@RestController
@RequestMapping("/admin")
public class AdminController {

    private final AdminUserService service;
    private final StaffSettings staff;

    public AdminController(AdminUserService service, StaffSettings staff) {
        this.service = service;
        this.staff = staff;
    }

    @GetMapping("/overview")
    @PreAuthorize(Permissions.CAN_VIEW_OVERVIEW)
    public AdminOverviewResponse overview() {
        return service.overview();
    }

    /** Without page: every student and evaluator. With page: {items, total, page, page_size}. */
    @GetMapping("/users")
    @PreAuthorize(Permissions.CAN_READ_STUDENTS)
    public Object users(
            @RequestParam(required = false) @Min(1) Integer page,
            @RequestParam(name = "page_size", defaultValue = "15") @Min(1) @Max(100) int pageSize,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) @Size(max = 200) String q,
            @RequestParam(name = "university_id", required = false) String universityId,
            @RequestParam(name = "product_id", required = false) String productId) {
        if (page == null) {
            return service.listAll();
        }
        return service.page(page, pageSize, role, q, universityId, productId);
    }

    @GetMapping("/users/export")
    @PreAuthorize(Permissions.CAN_MANAGE_STUDENTS)
    public ResponseEntity<byte[]> export(
            @RequestParam(defaultValue = "student") String role,
            @RequestParam(required = false) @Size(max = 200) String q,
            @RequestParam(name = "university_id", required = false) String universityId,
            @RequestParam(name = "product_id", required = false) String productId) {
        AdminUserService.CsvExport export = service.export(role, q, universityId, productId);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(export.filename()).build().toString())
                .body(export.content().getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/user/{userId}")
    @PreAuthorize(Permissions.CAN_MANAGE_STUDENTS)
    public UserResponse user(@PathVariable UUID userId) {
        return service.get(userId);
    }

    @PatchMapping("/user/{userId}")
    @PreAuthorize(Permissions.CAN_MANAGE_STUDENTS)
    public UserResponse updateUser(@PathVariable UUID userId, @Valid @RequestBody UserUpdateRequest request) {
        return service.updateName(userId, request.name());
    }

    @DeleteMapping("/user/{userId}")
    @PreAuthorize(Permissions.SUPER_ADMIN)
    public MessageResponse deleteStudent(@PathVariable UUID userId) {
        service.deleteStudent(userId);
        return new MessageResponse("User deleted successfully");
    }

    @GetMapping("/evaluators/pending")
    @PreAuthorize(Permissions.CAN_READ_EVALUATORS)
    public List<UserResponse> pendingEvaluators() {
        return service.evaluators("pending");
    }

    @GetMapping("/evaluators")
    @PreAuthorize(Permissions.CAN_READ_EVALUATORS)
    public List<UserResponse> evaluators(
            @RequestParam(name = "approval_status", required = false) String approvalStatus) {
        return service.evaluators(approvalStatus);
    }

    @GetMapping("/evaluators/{userId}")
    @PreAuthorize(Permissions.CAN_MANAGE_EVALUATORS)
    public UserResponse evaluator(@PathVariable UUID userId) {
        return service.evaluator(userId);
    }

    @PostMapping("/evaluators/{userId}/approve")
    @PreAuthorize(Permissions.CAN_MANAGE_EVALUATORS)
    public UserResponse approve(@PathVariable UUID userId) {
        staff.assertLocallyManaged();
        return service.approve(userId);
    }

    @DeleteMapping("/evaluators/{userId}")
    @PreAuthorize(Permissions.SUPER_ADMIN)
    public MessageResponse deleteEvaluator(@PathVariable UUID userId) {
        staff.assertLocallyManaged();
        service.deleteEvaluator(userId);
        return new MessageResponse("User deleted successfully");
    }
}
