package com.onecard.device.api;

import com.onecard.device.api.dto.DoorAccessAuditEventDTO;
import com.onecard.device.api.dto.DoorAccessAuditEventType;
import com.onecard.device.api.dto.DoorAccessAuditOutcome;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class DoorAccessAuditEventContractTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void acceptsTheFourRequiredAuditableEventCategories() {
        assertThat(validator.validate(event(DoorAccessAuditEventType.REVOCATION, "person-ref", null))).isEmpty();
        assertThat(validator.validate(event(DoorAccessAuditEventType.FIRE_RELEASE, null, null))).isEmpty();
        assertThat(validator.validate(event(DoorAccessAuditEventType.SNAPSHOT_EXPIRY, null, 7L))).isEmpty();
        assertThat(validator.validate(event(DoorAccessAuditEventType.CONSUMPTION_FREEZE, "credential-ref", null)))
                .isEmpty();
        assertThat(validator.validate(new DoorAccessAuditEventDTO(1, UUID.randomUUID(),
                DoorAccessAuditEventType.KEY_ROTATION, DoorAccessAuditOutcome.APPLIED, null, "north-zone",
                "operator-ref", null, null, "OLD_KEY_REVOKED"))).isEmpty();
    }

    @Test
    void requiresTheReferenceNeededToInterpretAnAuditEvent() {
        assertThat(validator.validate(event(DoorAccessAuditEventType.REVOCATION, null, null))).isNotEmpty();
        assertThat(validator.validate(event(DoorAccessAuditEventType.SNAPSHOT_EXPIRY, null, null))).isNotEmpty();
        assertThat(validator.validate(new DoorAccessAuditEventDTO(1, UUID.randomUUID(),
                DoorAccessAuditEventType.KEY_ROTATION, DoorAccessAuditOutcome.APPLIED, null, null,
                "operator-ref", null, null, "OLD_KEY_REVOKED"))).isNotEmpty();
    }

    @Test
    void acceptsSourceRevocationEventsScopedToAnAuthorizationScope() {
        var revocation = new DoorAccessAuditEventDTO(1, UUID.randomUUID(), DoorAccessAuditEventType.REVOCATION,
                DoorAccessAuditOutcome.APPLIED, null, "north-campus", "hr-source", "person-ref", null,
                "SOURCE_REVOCATION");

        assertThat(validator.validate(revocation)).isEmpty();
    }

    @Test
    void requiresCredentialReferenceAndUsedAtTogetherForASingleUsePassage() {
        var missingUsedAt = new DoorAccessAuditEventDTO(1, UUID.randomUUID(),
                DoorAccessAuditEventType.PASSAGE_DECISION, DoorAccessAuditOutcome.ACCEPTED, "door-1",
                "north-campus", null, "person-ref", 3L, "GRANTED", "temporary-code-ref", null);
        var validUse = new DoorAccessAuditEventDTO(1, UUID.randomUUID(),
                DoorAccessAuditEventType.PASSAGE_DECISION, DoorAccessAuditOutcome.ACCEPTED, "door-1",
                "north-campus", null, "person-ref", 3L, "GRANTED", "temporary-code-ref",
                Instant.parse("2026-12-10T12:00:00Z"));

        assertThat(validator.validate(missingUsedAt)).isNotEmpty();
        assertThat(validator.validate(validUse)).isEmpty();
    }

    private static DoorAccessAuditEventDTO event(DoorAccessAuditEventType type, String subjectRef,
            Long snapshotVersion) {
        return new DoorAccessAuditEventDTO(1, UUID.randomUUID(), type, DoorAccessAuditOutcome.APPLIED, "door-1",
                null, null, subjectRef, snapshotVersion, "approved-test-reason");
    }
}
