package com.challazo.auth.product.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.challazo.auth.common.Ist;
import com.challazo.auth.product.Product;
import com.challazo.auth.product.ProductCategory;

/** A product for the admin screens. */
public record ProductResponse(
        UUID id,
        String name,
        ProductCategory category,
        boolean associateAllNiatCampuses,
        boolean profileVerificationEnabled,
        boolean isActive,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {

    public static ProductResponse from(Product p) {
        return new ProductResponse(p.getId(), p.getName(), p.getCategory(), p.isAssociateAllNiatCampuses(),
                p.isProfileVerificationEnabled(), p.isActive(), Ist.of(p.getCreatedAt()), Ist.of(p.getUpdatedAt()));
    }
}
