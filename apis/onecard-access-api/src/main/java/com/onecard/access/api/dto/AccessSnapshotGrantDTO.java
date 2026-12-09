package com.onecard.access.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Min;

import java.time.Instant;

public record AccessSnapshotGrantDTO(
        @NotBlank @Size(max = 64) String sourceSystem,
        @Min(1) long sourceRevision,
        @NotBlank @Size(max = 128) String subjectRef,
        @NotBlank @Size(max = 128) String permissionRef,
        @NotNull Instant validFrom,
        @NotNull Instant validUntil) {

    @AssertTrue(message = "Snapshot grant must expire after it becomes valid")
    @JsonIgnore
    public boolean isValidTimeWindow() {
        return validFrom != null && validUntil != null && validUntil.isAfter(validFrom);
    }
}
