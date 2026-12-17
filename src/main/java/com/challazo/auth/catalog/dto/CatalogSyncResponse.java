package com.challazo.auth.catalog.dto;

/** What a full sync changed, per kind. */
public record CatalogSyncResponse(Counts products, Counts universities, Counts batches) {

    /**
     * created / updated: rows written with Challazo's ID. replaced: rows with the same name but
     * another ID that were deleted to make room. deleted / deactivated: rows missing from the
     * request, deleted when unused, otherwise marked inactive.
     */
    public record Counts(int created, int updated, int replaced, int deleted, int deactivated) {
    }
}
