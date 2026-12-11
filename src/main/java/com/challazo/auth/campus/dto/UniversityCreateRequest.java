package com.challazo.auth.campus.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.challazo.auth.campus.CollegeType;

/**
 * Create a university. college_type defaults to NIAT. total_students is optional and
 * allowed only for NIAT.
 */
public record UniversityCreateRequest(
        @NotBlank @Size(max = 200) String name,
        @NotBlank @Size(max = 200) String location,
        CollegeType collegeType,
        @Min(1) @Max(1_000_000) Integer totalStudents) {

    @AssertTrue(message = "Total students applies only when college type is NIAT")
    public boolean isTotalStudentsOnlyForNiat() {
        return totalStudents == null || collegeType == null || collegeType == CollegeType.NIAT;
    }
}
