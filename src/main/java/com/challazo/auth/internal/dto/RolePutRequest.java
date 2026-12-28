package com.challazo.auth.internal.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** PUT /internal/roles/{id}: the role's full state. permissions replaces the role's list. */
public record RolePutRequest(
        @NotBlank @Size(max = 80) String name,
        @NotNull List<String> permissions) {
}
