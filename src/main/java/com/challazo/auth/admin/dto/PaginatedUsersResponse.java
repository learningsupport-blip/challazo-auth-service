package com.challazo.auth.admin.dto;

import java.util.List;

import com.challazo.auth.user.dto.UserResponse;

public record PaginatedUsersResponse(List<UserResponse> items, long total, int page, int pageSize) {
}
