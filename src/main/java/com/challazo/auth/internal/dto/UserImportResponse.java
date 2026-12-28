package com.challazo.auth.internal.dto;

import java.util.List;

/**
 * What an import did: counts, and one line per user that needs a look (skipped, matched an
 * existing user, or imported with something left out). Never carries password hashes.
 */
public record UserImportResponse(int total, int created, int updated, int matchedExisting, int skipped,
        List<Problem> problems) {

    /** result: created, updated, matched_existing or skipped. */
    public record Problem(String legacyUid, String email, String result, String reason) {
    }
}
