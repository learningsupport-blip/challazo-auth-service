package com.challazo.auth.user;

import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Account roles, with the same values as challazo-backend: super_admin, admin, custom
 * (a staff user with a custom role), evaluator, student.
 */
public enum UserRole {
    SUPER_ADMIN("super_admin"),
    ADMIN("admin"),
    CUSTOM("custom"),
    EVALUATOR("evaluator"),
    STUDENT("student");

    private final String value;

    UserRole(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    /** Staff accounts: Super Admin, Admin and custom roles. */
    public boolean isStaff() {
        return this == SUPER_ADMIN || this == ADMIN || this == CUSTOM;
    }

    public static UserRole fromValue(String value) {
        for (UserRole role : values()) {
            if (role.value.equals(value)) {
                return role;
            }
        }
        throw new IllegalArgumentException("Unknown role: " + value);
    }

    @Converter
    public static class DbConverter implements AttributeConverter<UserRole, String> {

        @Override
        public String convertToDatabaseColumn(UserRole role) {
            return role == null ? null : role.value;
        }

        @Override
        public UserRole convertToEntityAttribute(String value) {
            return value == null ? null : fromValue(value);
        }
    }
}
