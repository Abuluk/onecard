package com.onecard.clearing.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;

public record ReconciliationReportQuery(
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant registeredFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant registeredTo,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDay,
        @Size(max = 64) String channelId,
        @Size(max = 32) String status,
        @Size(max = 64) String differenceCode,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant registeredAtCutoff,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant afterCreatedAt,
        UUID afterImportId,
        @Min(1) @Max(100) int limit) {
}
