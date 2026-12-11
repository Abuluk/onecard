package com.onecard.access.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public record AccessAuditArchiveCreateDTO(
        @NotNull Instant rangeStart,
        @NotNull Instant rangeEnd) {

    @AssertTrue(message = "rangeEnd must be after rangeStart")
    public boolean isOrderedRange() {
        return rangeStart == null || rangeEnd == null || rangeEnd.isAfter(rangeStart);
    }
}
