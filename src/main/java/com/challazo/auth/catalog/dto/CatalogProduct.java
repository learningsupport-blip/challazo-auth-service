package com.challazo.auth.catalog.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A product as challazo-backend stores it in Firestore (products collection). Other document
 * fields (created_by, created_at, updated_at, ...) are ignored. id is needed only in a full sync;
 * on PUT the path gives it. Missing flags default like challazo-backend reads them:
 * associate_all_niat_campuses and profile_verification_enabled false, is_active true.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CatalogProduct(
        String id,
        @NotBlank @Size(max = 100) String name,
        @NotBlank String category,
        Boolean associateAllNiatCampuses,
        Boolean profileVerificationEnabled,
        Boolean isActive) {
}
