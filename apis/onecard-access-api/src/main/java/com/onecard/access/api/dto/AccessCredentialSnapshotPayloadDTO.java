package com.onecard.access.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** Immutable, separately versioned credential state for one tenant and access scope. */
public record AccessCredentialSnapshotPayloadDTO(
        @NotNull UUID snapshotId,
        @NotBlank @Size(max = 64) String tenantId,
        @NotBlank @Size(max = 128) String scopeRef,
        @Min(1) long version,
        @NotNull Instant issuedAt,
        @NotNull Instant expiresAt,
        @NotNull List<@NotNull @Valid AccessCredentialSnapshotEntryDTO> credentials) {

    public AccessCredentialSnapshotPayloadDTO {
        if (credentials != null) {
            credentials = credentials.stream()
                    .sorted(Comparator.comparing(AccessCredentialSnapshotEntryDTO::credentialRef,
                            Comparator.nullsFirst(Comparator.naturalOrder())))
                    .toList();
        }
    }

    @AssertTrue(message = "Credential snapshot must expire after issuance")
    @JsonIgnore
    public boolean isValidTimeWindow() {
        return issuedAt != null && expiresAt != null && expiresAt.isAfter(issuedAt);
    }

    @AssertTrue(message = "Credential snapshot must not contain duplicate credential references")
    @JsonIgnore
    public boolean hasUniqueCredentialReferences() {
        return credentials != null && credentials.stream()
                .map(AccessCredentialSnapshotEntryDTO::credentialRef)
                .allMatch(new HashSet<>()::add);
    }
}
