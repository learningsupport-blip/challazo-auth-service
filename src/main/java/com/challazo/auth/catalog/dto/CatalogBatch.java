package com.challazo.auth.catalog.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A batch as challazo-backend stores it in Firestore (batches collection). The university must
 * already be here (or be in the same sync request). total_students below 1 or missing is unset.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CatalogBatch(
        String id,
        @NotBlank String universityId,
        @NotBlank @Size(max = 100) String name,
        Integer totalStudents,
        Boolean isActive) {
}
