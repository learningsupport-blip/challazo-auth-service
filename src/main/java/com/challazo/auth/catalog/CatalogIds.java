package com.challazo.auth.catalog;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import com.challazo.auth.common.AppException;

/**
 * Catalog IDs come from Challazo as 32-character hex UUIDs without hyphens
 * ("3f2b...9c1d"). The usual hyphenated form is accepted as well. Both are the same UUID here.
 */
public final class CatalogIds {

    private static final Pattern HEX = Pattern.compile("[0-9a-fA-F]{32}");
    private static final Pattern HYPHENATED =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private CatalogIds() {
    }

    /** The UUID, or 422 VALIDATION_ERROR naming the field. */
    public static UUID parse(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw AppException.validation(field + ": ID is required");
        }
        return tryParse(raw).orElseThrow(() ->
                AppException.validation(field + ": ID must be a 32-character hex ID or a UUID"));
    }

    /**
     * The UUID in either form, or empty. For IDs clients send (product, campus, batch): after the
     * catalog sync they may come in Challazo's form, which {@link UUID#fromString} rejects.
     */
    public static Optional<UUID> tryParse(String raw) {
        String value = raw == null ? "" : raw.strip();
        if (HEX.matcher(value).matches()) {
            value = value.substring(0, 8) + "-" + value.substring(8, 12) + "-" + value.substring(12, 16) + "-"
                    + value.substring(16, 20) + "-" + value.substring(20);
        } else if (!HYPHENATED.matcher(value).matches()) {
            return Optional.empty();
        }
        return Optional.of(UUID.fromString(value));
    }

    /** Challazo's form of the ID: 32 lower-case hex characters. */
    public static String hex(UUID id) {
        return id.toString().replace("-", "");
    }
}
