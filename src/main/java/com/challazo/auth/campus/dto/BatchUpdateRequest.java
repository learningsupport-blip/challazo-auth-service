package com.challazo.auth.campus.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Rename a batch. It stays on the same university. Omit total_students to keep it. */
public record BatchUpdateRequest(
        @NotBlank @Size(max = 100) String name,
        @Min(1) @Max(1_000_000) Integer totalStudents) {
}
