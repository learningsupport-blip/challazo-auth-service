package com.challazo.auth.product.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.challazo.auth.product.ProductCategory;

/**
 * Admin creates a product. Omitted flags default to: associate_all_niat_campuses false,
 * profile_verification_enabled false, is_active true.
 */
public record ProductCreateRequest(
        @NotBlank @Size(max = 100) String name,
        @NotNull ProductCategory category,
        Boolean associateAllNiatCampuses,
        Boolean profileVerificationEnabled,
        Boolean isActive) {
}
