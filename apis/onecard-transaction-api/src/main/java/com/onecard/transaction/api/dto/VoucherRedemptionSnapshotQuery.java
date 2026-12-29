package com.onecard.transaction.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

public record VoucherRedemptionSnapshotQuery(
        @NotNull Instant from,
        @NotNull Instant to,
        Instant afterRedeemedAt,
        UUID afterRedemptionId,
        @Min(1) @Max(500) int limit,
        Instant snapshotAt) {
}
