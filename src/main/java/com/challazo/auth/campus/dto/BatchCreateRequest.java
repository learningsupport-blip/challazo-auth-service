package com.challazo.auth.campus.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A batch at one university. name is the label students pick, for example "2024-2028". */
public record BatchCreateRequest(
        @NotBlank @Size(max = 100) String name,
        @NotNull @Min(1) @Max(1_000_000) Integer totalStudents) {
}
