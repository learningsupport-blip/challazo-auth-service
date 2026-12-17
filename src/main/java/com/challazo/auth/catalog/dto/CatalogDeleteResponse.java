package com.challazo.auth.catalog.dto;

import java.util.UUID;

/** result is "deleted", or "deactivated" when users still use the row. */
public record CatalogDeleteResponse(UUID id, String result) {
}
