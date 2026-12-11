package com.challazo.auth.access.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RoleCreateRequest(@NotBlank @Size(max = 80) String name, List<String> permissions) {
}
