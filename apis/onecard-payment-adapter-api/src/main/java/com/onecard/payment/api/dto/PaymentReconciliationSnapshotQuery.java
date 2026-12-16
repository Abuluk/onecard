package com.onecard.payment.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

public record PaymentReconciliationSnapshotQuery(
        @NotBlank String channelId,
        @NotNull Instant from,
        @NotNull Instant to,
        UUID afterPaymentId,
        @Min(1) @Max(500) int limit,
        Instant snapshotAt) {
}
