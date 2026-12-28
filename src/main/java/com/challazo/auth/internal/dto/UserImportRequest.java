package com.challazo.auth.internal.dto;

import java.util.List;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Up to 500 users per request. */
public record UserImportRequest(@NotNull @Size(max = 500) List<@NotNull ImportedUser> users) {
}
