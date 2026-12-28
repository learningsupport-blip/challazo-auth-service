package com.challazo.auth.internal.dto;

import java.util.List;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * POST /internal/roles/sync. The entries are not validated here: a bad one is reported and
 * skipped, and the others are still saved.
 */
public record RoleSyncRequest(@NotNull @Size(max = 500) List<@NotNull Entry> roles) {

    public record Entry(String id, String name, List<String> permissions) {
    }
}
