package com.onecard.access.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** Minimized credential state for a credential-only snapshot, without raw card or biometric material. */
public record AccessCredentialSnapshotEntryDTO(
        @NotBlank @Size(max = 128) String credentialRef,
        @NotBlank @Size(max = 128) String subjectRef,
        @NotBlank @Size(max = 64) String credentialType,
        boolean temporary,
        boolean singleUse,
        boolean lifecycleStateKnown,
        @NotNull Instant validFrom,
        @NotNull Instant validUntil,
        Instant usedAt,
        Instant revokedAt) {

    @AssertTrue(message = "Credential must expire after it becomes valid")
    @JsonIgnore
    public boolean isValidTimeWindow() {
        return validFrom != null && validUntil != null && validUntil.isAfter(validFrom);
    }

    @AssertTrue(message = "Temporary credentials must be single-use and have a known lifecycle state")
    @JsonIgnore
    public boolean hasConsistentTemporaryState() {
        return !temporary || (singleUse && lifecycleStateKnown);
    }
}
