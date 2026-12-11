package com.challazo.auth.common;

import java.util.regex.Pattern;

/** E.164 phone numbers, the same rules as challazo-backend's app/utils/phone.py. */
public final class Phones {

    private static final Pattern E164 = Pattern.compile("^\\+[1-9]\\d{7,14}$");

    private Phones() {
    }

    /**
     * Accepts {@code +919876543210}, {@code 919876543210}, {@code 0091...} or a 10-digit
     * Indian number (gets +91). Spaces and dashes are ignored.
     *
     * @throws AppException 422 VALIDATION_ERROR naming {@code field} when it isn't a valid number
     */
    public static String normalizeE164(String value, String field) {
        String raw = value == null ? "" : value.strip().replace(" ", "").replace("-", "");
        if (raw.isEmpty()) {
            throw invalid(field, "Mobile number is required");
        }
        if (raw.startsWith("00")) {
            raw = "+" + raw.substring(2);
        }
        String digits;
        if (raw.startsWith("+")) {
            digits = "+" + raw.replaceAll("\\D", "");
        } else {
            String only = raw.replaceAll("\\D", "");
            if (only.length() == 10) {
                digits = "+91" + only;
            } else if (only.startsWith("91") && only.length() == 12) {
                digits = "+" + only;
            } else {
                digits = "+" + only;
            }
        }
        if (!E164.matcher(digits).matches()) {
            throw invalid(field, "Mobile number must be a valid E.164 number");
        }
        return digits;
    }

    private static AppException invalid(String field, String message) {
        return AppException.validation(field + ": " + message);
    }
}
