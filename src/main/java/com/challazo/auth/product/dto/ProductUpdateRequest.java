package com.challazo.auth.product.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.challazo.auth.product.ProductCategory;

/** Partial update. Omitted (or null) fields keep their stored value. */
public record ProductUpdateRequest(
        @Size(max = 100) @Pattern(regexp = ".*\\S.*", message = "must not be blank") String name,
        ProductCategory category,
        Boolean associateAllNiatCampuses,
        Boolean profileVerificationEnabled,
        Boolean isActive) {
}
