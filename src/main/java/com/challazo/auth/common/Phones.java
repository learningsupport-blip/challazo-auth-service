package com.challazo.auth.common;

import java.util.regex.Pattern;

/** Mobile numbers: exactly 10 digits, stored as entered (no +91, spaces or dashes). */
public final class Phones {

    /** For {@code @Pattern} on request fields. */
    public static final String TEN_DIGITS = "[0-9]{10}";
    public static final String TEN_DIGITS_MESSAGE = "Mobile number must be exactly 10 digits";

    private static final Pattern TEN_DIGITS_PATTERN = Pattern.compile(TEN_DIGITS);

    private Phones() {
    }

    /**
     * The number itself when it is exactly 10 digits (0-9).
     *
     * @throws AppException 422 VALIDATION_ERROR naming {@code field} otherwise
     */
    public static String tenDigits(String value, String field) {
        if (value == null || !TEN_DIGITS_PATTERN.matcher(value).matches()) {
            throw AppException.validation(field + ": " + TEN_DIGITS_MESSAGE);
        }
        return value;
    }
}
