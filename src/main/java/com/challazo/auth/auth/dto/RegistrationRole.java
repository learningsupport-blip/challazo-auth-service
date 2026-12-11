package com.challazo.auth.auth.dto;

import com.fasterxml.jackson.annotation.JsonValue;

/** Roles a person can pick on the public register screen. */
public enum RegistrationRole {
    STUDENT("student"),
    EVALUATOR("evaluator");

    private final String value;

    RegistrationRole(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }
}
