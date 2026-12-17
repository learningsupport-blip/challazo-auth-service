package com.challazo.auth.campus.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.challazo.auth.campus.Batch;
import com.challazo.auth.common.Ist;

/** One batch, always tied to a single university. */
public record BatchResponse(
        UUID id,
        UUID universityId,
        String universityName,
        String name,
        Integer totalStudents,
        UUID createdBy,
        boolean isActive,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {

    public static BatchResponse from(Batch b) {
        return new BatchResponse(b.getId(), b.getUniversity().getId(), b.getUniversity().getName(), b.getName(),
                b.getTotalStudents(), b.getCreatedBy(), b.isActive(), Ist.of(b.getCreatedAt()), Ist.of(b.getUpdatedAt()));
    }
}
