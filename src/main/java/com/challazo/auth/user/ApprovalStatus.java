package com.challazo.auth.user;

import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** Evaluators are pending until an admin approves them. Students are approved. */
public enum ApprovalStatus {
    PENDING("pending"),
    APPROVED("approved");

    private final String value;

    ApprovalStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    public static ApprovalStatus fromValue(String value) {
        for (ApprovalStatus status : values()) {
            if (status.value.equals(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("Unknown approval status: " + value);
    }

    @Converter
    public static class DbConverter implements AttributeConverter<ApprovalStatus, String> {

        @Override
        public String convertToDatabaseColumn(ApprovalStatus status) {
            return status == null ? null : status.value;
        }

        @Override
        public ApprovalStatus convertToEntityAttribute(String value) {
            return value == null ? null : fromValue(value);
        }
    }
}
