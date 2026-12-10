package com.onecard.access.dto;

import com.onecard.access.entity.AccessAuditEventType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.Instant;

public record AccessAuditEventQuery(
        @NotNull AccessAuditEventType eventType,
        @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant occurredFrom,
        @NotNull @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant occurredTo,
        @Size(max = 128) String doorId,
        @Size(max = 128) String scopeRef,
        @Size(max = 128) String subjectRef,
        @Min(0) int page,
        @Min(1) @Max(100) int size) {

    @AssertTrue(message = "Audit query end time must be after start time")
    public boolean isValidTimeRange() {
        return occurredFrom != null && occurredTo != null && occurredTo.isAfter(occurredFrom);
    }
}
