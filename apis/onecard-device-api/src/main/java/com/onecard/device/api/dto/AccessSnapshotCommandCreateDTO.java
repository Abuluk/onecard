package com.onecard.device.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record AccessSnapshotCommandCreateDTO(
        @NotNull UUID snapshotId,
        @NotBlank @Size(max = 128) String scopeRef,
        @Min(1) long snapshotVersion,
        @NotBlank @Pattern(regexp = "^[a-f0-9]{64}$") String snapshotDigest,
        @NotNull Instant expiresAt,
        @NotNull JsonNode signedSnapshot,
        JsonNode signedCredentialSnapshot,
        JsonNode signedConsumptionSnapshot) {

    public AccessSnapshotCommandCreateDTO(UUID snapshotId, String scopeRef, long snapshotVersion,
            String snapshotDigest, Instant expiresAt, JsonNode signedSnapshot) {
        this(snapshotId, scopeRef, snapshotVersion, snapshotDigest, expiresAt, signedSnapshot, null, null);
    }

    public AccessSnapshotCommandCreateDTO(UUID snapshotId, String scopeRef, long snapshotVersion,
            String snapshotDigest, Instant expiresAt, JsonNode signedSnapshot, JsonNode signedCredentialSnapshot) {
        this(snapshotId, scopeRef, snapshotVersion, snapshotDigest, expiresAt, signedSnapshot,
                signedCredentialSnapshot, null);
    }

    @AssertTrue(message = "Signed access snapshot must be a JSON object")
    @JsonIgnore
    public boolean isSignedSnapshotObject() {
        return signedSnapshot != null && signedSnapshot.isObject();
    }

    @AssertTrue(message = "Signed credential snapshot must be a JSON object when provided")
    @JsonIgnore
    public boolean isSignedCredentialSnapshotObject() {
        return signedCredentialSnapshot == null || signedCredentialSnapshot.isObject();
    }

    @AssertTrue(message = "Signed consumption snapshot must be a JSON object when provided")
    @JsonIgnore
    public boolean isSignedConsumptionSnapshotObject() {
        return signedConsumptionSnapshot == null || signedConsumptionSnapshot.isObject();
    }
}
