package com.onecard.device.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.UUID;
import java.time.Instant;

/** Normalized, vendor-neutral door audit payload carried by the ACCESS event envelope. */
public record DoorAccessAuditEventDTO(
        @Min(1) @Max(1) int eventSchemaVersion,
        @NotNull UUID eventId,
        @NotNull DoorAccessAuditEventType eventType,
        @NotNull DoorAccessAuditOutcome outcome,
        @Size(max = 128) String doorId,
        @Size(max = 128) String scopeRef,
        @Size(max = 128) String actorRef,
        @Size(max = 128) String subjectRef,
        @Positive Long snapshotVersion,
        @Size(max = 64) String reasonCode,
        @Size(max = 128) String credentialRef,
        Instant usedAt) {

    public DoorAccessAuditEventDTO(int eventSchemaVersion, UUID eventId, DoorAccessAuditEventType eventType,
            DoorAccessAuditOutcome outcome, String doorId, String scopeRef, String actorRef, String subjectRef,
            Long snapshotVersion, String reasonCode) {
        this(eventSchemaVersion, eventId, eventType, outcome, doorId, scopeRef, actorRef, subjectRef,
                snapshotVersion, reasonCode, null, null);
    }

    @AssertTrue(message = "Door audit event is missing a category-specific reference")
    @JsonIgnore
    public boolean isCategoryReferencePresent() {
        if (eventType == null) return false;
        return switch (eventType) {
            case PASSAGE_DECISION -> hasText(subjectRef)
                    && ((credentialRef == null && usedAt == null) || (hasText(credentialRef) && usedAt != null));
            case REVOCATION, CONSUMPTION_FREEZE -> hasText(subjectRef);
            case SNAPSHOT_EXPIRY -> snapshotVersion != null && snapshotVersion > 0;
            case FIRE_RELEASE -> hasText(doorId);
            case KEY_ROTATION -> hasText(scopeRef);
        };
    }

    @AssertTrue(message = "Door audit event must identify a door or a policy scope")
    @JsonIgnore
    public boolean hasEventScope() {
        return hasText(doorId) || hasText(scopeRef);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
