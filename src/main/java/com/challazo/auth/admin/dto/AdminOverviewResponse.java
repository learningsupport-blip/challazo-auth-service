package com.challazo.auth.admin.dto;

import java.util.List;
import java.util.UUID;

/** Overview cards. total_users is students plus evaluators. */
public record AdminOverviewResponse(
        long totalUsers,
        long studentCount,
        long evaluatorCount,
        long pendingCount,
        List<PendingEvaluator> pendingEvaluators) {

    public record PendingEvaluator(UUID id, String name, String email) {
    }
}
