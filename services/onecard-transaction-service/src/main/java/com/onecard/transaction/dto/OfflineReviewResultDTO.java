package com.onecard.transaction.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

public record OfflineReviewResultDTO(@NotBlank @Size(max = 128) String eventId,
        @NotBlank @Size(max = 128) String reviewOperationId, @NotBlank @Size(max = 128) String offlineOperationId,
        @NotNull UUID reservationId, @NotNull @Positive BigDecimal amount, @NotNull Decision decision, UUID journalId) {
    public enum Decision { APPROVED, COMPENSATING, COMPENSATED }
}
