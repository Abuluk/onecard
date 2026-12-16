package com.onecard.account.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

public record AccountJournalSnapshotQuery(
        @NotNull Instant from,
        @NotNull Instant to,
        Instant afterCreatedAt,
        UUID afterJournalId,
        @Min(1) @Max(500) int limit,
        Instant snapshotAt) {
}
