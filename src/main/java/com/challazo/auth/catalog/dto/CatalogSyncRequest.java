package com.challazo.auth.catalog.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * Challazo's whole catalog. Every list is required: an empty list means "none", so anything
 * here that is not in it is deleted (or marked inactive while users still use it).
 */
public record CatalogSyncRequest(
        @NotNull List<@Valid CatalogProduct> products,
        @NotNull List<@Valid CatalogUniversity> universities,
        @NotNull List<@Valid CatalogBatch> batches) {
}
