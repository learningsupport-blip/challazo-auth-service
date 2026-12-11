package com.challazo.auth.access.dto;

import java.time.OffsetDateTime;
import java.util.List;

public record RoleResponse(
        String id,
        String name,
        String key,
        boolean builtIn,
        boolean assignable,
        List<String> permissions,
        String summary,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {
}
