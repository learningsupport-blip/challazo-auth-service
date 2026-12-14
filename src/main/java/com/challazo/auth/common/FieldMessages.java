package com.challazo.auth.common;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;

import jakarta.validation.ConstraintViolation;

/**
 * Validation messages users can read. The built-in Jakarta texts ("must not be blank", "size
 * must be between 8 and 20", ...) become sentences that name the field ("First name is required",
 * "Session ID must be at most 80 characters"). Messages written on the constraint stay as they
 * are; one written as a fragment ("must not be blank") gets the field label in front.
 */
public final class FieldMessages {

    private static final Map<String, String> LABELS = Map.of(
            "is_nxtwave_student", "NxtWave product (yes or no)",
            "is_active", "Active");

    private FieldMessages() {
    }

    /**
     * @param field     the JSON field or parameter name, e.g. {@code first_name}
     * @param violation the failed constraint, or null when unknown
     * @param fallback  the message Spring resolved
     */
    public static String of(String field, ConstraintViolation<?> violation, String fallback) {
        String label = label(field);
        if (violation != null && isBuiltIn(violation.getMessageTemplate())) {
            return builtIn(label, violation);
        }
        if (fallback == null || fallback.isBlank()) {
            return label + " is invalid";
        }
        return Character.isLowerCase(fallback.charAt(0)) ? label + " " + fallback : fallback;
    }

    private static boolean isBuiltIn(String template) {
        return template != null && (template.startsWith("{jakarta.validation.constraints.")
                || template.startsWith("{org.hibernate.validator.constraints."));
    }

    private static String builtIn(String label, ConstraintViolation<?> v) {
        Map<String, Object> attrs = v.getConstraintDescriptor().getAttributes();
        Object value = v.getInvalidValue();
        String type = v.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName();
        return switch (type) {
            case "NotNull", "NotEmpty" -> label + " is required";
            case "NotBlank" -> value == null ? label + " is required" : label + " must not be blank";
            case "Size" -> size(label, (Integer) attrs.get("min"), (Integer) attrs.get("max"), value);
            case "Email" -> label + " must be a valid email address";
            case "Min", "DecimalMin" -> label + " must be at least " + attrs.get("value");
            case "Max", "DecimalMax" -> label + " must be at most " + attrs.get("value");
            case "Positive" -> label + " must be greater than 0";
            case "PositiveOrZero" -> label + " must be 0 or more";
            case "Pattern" -> label + " has an invalid format";
            default -> label + " " + v.getMessage();
        };
    }

    private static String size(String label, int min, int max, Object value) {
        boolean items = value instanceof Collection<?> || value instanceof Map<?, ?> || value instanceof Object[];
        String unit = items ? "items" : "characters";
        int length = value instanceof CharSequence s ? s.length()
                : value instanceof Collection<?> c ? c.size()
                : value instanceof Map<?, ?> m ? m.size()
                : value instanceof Object[] a ? a.length : -1;
        if (length >= 0 && length < min) {
            if (min == 1) {
                return items ? label + " must have at least 1 item" : label + " must not be empty";
            }
            return label + " must be at least " + min + " " + unit;
        }
        if (length > max || min == 0) {
            return label + " must be at most " + max + " " + unit;
        }
        if (max == Integer.MAX_VALUE) {
            return label + " must be at least " + min + " " + unit;
        }
        return label + " must be between " + min + " and " + max + " " + unit;
    }

    /** "first_name" -> "First name", "session_id" -> "Session ID", "niat_id" -> "NIAT ID". */
    static String label(String field) {
        String name = field == null ? "" : field;
        int cut = Math.max(name.lastIndexOf('.'), name.lastIndexOf(']'));
        if (cut >= 0) {
            name = name.substring(cut + 1);
        }
        if (LABELS.containsKey(name)) {
            return LABELS.get(name);
        }
        if (name.isEmpty()) {
            return "Value";
        }
        StringBuilder out = new StringBuilder();
        for (String word : name.split("_")) {
            if (word.isEmpty()) {
                continue;
            }
            String w = switch (word.toLowerCase(Locale.ROOT)) {
                case "id" -> "ID";
                case "ids" -> "IDs";
                case "niat" -> "NIAT";
                case "nxtwave" -> "NxtWave";
                case "otp" -> "OTP";
                default -> word.toLowerCase(Locale.ROOT);
            };
            if (out.isEmpty()) {
                w = Character.toUpperCase(w.charAt(0)) + w.substring(1);
                out.append(w);
            } else {
                out.append(' ').append(w);
            }
        }
        return out.toString();
    }
}
