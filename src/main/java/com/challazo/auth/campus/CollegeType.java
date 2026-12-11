package com.challazo.auth.campus;

import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Stored on the university and copied onto the student at registration.
 * "NIAT" asks for a NIAT ID; "Non NIAT" asks for a College ID.
 * The JSON and database value is the label ("NIAT" / "Non NIAT"), the same as challazo-backend.
 */
public enum CollegeType {
    NIAT("NIAT"),
    NON_NIAT("Non NIAT");

    private final String label;

    CollegeType(String label) {
        this.label = label;
    }

    @JsonValue
    public String label() {
        return label;
    }

    public static CollegeType fromLabel(String label) {
        for (CollegeType type : values()) {
            if (type.label.equals(label)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown college type: " + label);
    }

    @Converter
    public static class DbConverter implements AttributeConverter<CollegeType, String> {

        @Override
        public String convertToDatabaseColumn(CollegeType type) {
            return type == null ? null : type.label;
        }

        @Override
        public CollegeType convertToEntityAttribute(String label) {
            return label == null ? null : fromLabel(label);
        }
    }
}
