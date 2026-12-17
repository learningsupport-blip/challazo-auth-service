package com.challazo.auth.catalog.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A university (NIAT campus) as challazo-backend stores it in Firestore (universities
 * collection). college_type "Non NIAT" is Non NIAT; anything else, or missing, is NIAT.
 * total_students is kept only for NIAT and only when it is 1 or more. Firestore has no is_active
 * for universities, so it defaults to true.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CatalogUniversity(
        String id,
        @NotBlank @Size(max = 200) String name,
        @NotBlank @Size(max = 200) String location,
        String collegeType,
        Integer totalStudents,
        Boolean isActive) {
}
