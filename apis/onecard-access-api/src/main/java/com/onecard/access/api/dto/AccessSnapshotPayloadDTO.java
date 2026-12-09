package com.onecard.access.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AccessSnapshotPayloadDTO(
        @NotNull UUID snapshotId,
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 128) String scopeRef,
        @Min(1) long version,
        @NotNull Instant issuedAt,
        @NotNull Instant expiresAt,
        @NotNull List<@NotNull @Valid AccessSnapshotGrantDTO> grants) {

    public AccessSnapshotPayloadDTO {
        if (grants != null) {
            grants = List.copyOf(grants);
        }
    }

    @AssertTrue(message = "Snapshot must expire after issuance")
    @JsonIgnore
    public boolean isValidTimeWindow() {
        return issuedAt != null && expiresAt != null && expiresAt.isAfter(issuedAt);
    }
}
