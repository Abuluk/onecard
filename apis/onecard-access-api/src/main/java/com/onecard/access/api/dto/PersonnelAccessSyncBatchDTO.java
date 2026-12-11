package com.onecard.access.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Bounded, ordered batch of HR master events. Event IDs provide durable idempotency. */
public record PersonnelAccessSyncBatchDTO(
        @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid PersonnelAccessSyncDTO> events) {
    public PersonnelAccessSyncBatchDTO {
        if (events != null) events = List.copyOf(events);
    }
}
