package com.challazo.auth.campus.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.challazo.auth.campus.CollegeType;
import com.challazo.auth.campus.University;
import com.challazo.auth.common.Ist;

/** A university. Use display_label ("{name}, {location}") as the dropdown text. */
public record UniversityResponse(
        UUID id,
        String name,
        String location,
        String displayLabel,
        CollegeType collegeType,
        Integer totalStudents,
        UUID createdBy,
        boolean isActive,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {

    public static UniversityResponse from(University u) {
        return new UniversityResponse(u.getId(), u.getName(), u.getLocation(), u.getDisplayLabel(),
                u.getCollegeType(), u.getTotalStudents(), u.getCreatedBy(), u.isActive(),
                Ist.of(u.getCreatedAt()), Ist.of(u.getUpdatedAt()));
    }
}
