package com.challazo.auth.access.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.challazo.auth.user.UserRole;

public record StaffUserResponse(
        UUID id,
        String firstName,
        String lastName,
        String name,
        String email,
        UserRole role,
        String customRoleId,
        String customRoleName,
        OffsetDateTime createdAt) {
}
