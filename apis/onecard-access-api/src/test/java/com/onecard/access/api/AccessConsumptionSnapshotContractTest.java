package com.onecard.access.api;

import com.onecard.access.api.dto.AccessConsumptionSnapshotPayloadDTO;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AccessConsumptionSnapshotContractTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void acceptsAValidCnyMinorUnitOfflineLimit() {
        AccessConsumptionSnapshotPayloadDTO payload = new AccessConsumptionSnapshotPayloadDTO(
                UUID.randomUUID(), "school-a", "north-zone", 1,
                Instant.parse("2026-12-10T12:00:00Z"), Instant.parse("2026-12-10T12:01:00Z"), 2500);

        assertThat(validator.validate(payload)).isEmpty();
    }

    @Test
    void rejectsAWindowThatEndsBeforeItStarts() {
        AccessConsumptionSnapshotPayloadDTO payload = new AccessConsumptionSnapshotPayloadDTO(
                UUID.randomUUID(), "school-a", "north-zone", 1,
                Instant.parse("2026-12-10T12:01:00Z"), Instant.parse("2026-12-10T12:00:00Z"), 2500);

        assertThat(validator.validate(payload)).hasSize(1);
    }
}
