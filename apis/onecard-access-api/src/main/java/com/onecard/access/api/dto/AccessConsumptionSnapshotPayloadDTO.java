package com.onecard.access.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Independently versioned offline consumption authorization limit in CNY minor units. */
public record AccessConsumptionSnapshotPayloadDTO(
        @NotNull UUID snapshotId,
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 128) String scopeRef,
        @Min(1) long version,
        @NotNull Instant issuedAt,
        @NotNull Instant expiresAt,
        @Min(0) long offlineLimitMinor) {

    @AssertTrue(message = "Consumption snapshot must expire after issuance")
    @JsonIgnore
    public boolean isValidTimeWindow() {
        return issuedAt != null && expiresAt != null && expiresAt.isAfter(issuedAt);
    }
}
