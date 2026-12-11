package com.challazo.auth.internal.dto;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Up to 500 user ids. */
public record UserLookupRequest(@NotNull @Size(max = 500) List<UUID> userIds) {
}
