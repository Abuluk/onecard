package com.onecard.transaction.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record TransactionReconciliationQuery(
        @NotNull Instant from,
        @NotNull Instant to,
        Instant afterCreatedAt,
        String afterOperationId,
        TransactionReconciliationType afterRecordType,
        @Min(1) @Max(500) int limit,
        Instant snapshotAt) {
}
