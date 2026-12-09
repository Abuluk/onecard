package com.onecard.access.api;

import com.onecard.access.api.dto.AccessSnapshotGrantDTO;
import com.onecard.access.api.dto.AccessSnapshotPayloadDTO;
import com.onecard.access.api.dto.SignedAccessSnapshotVO;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessSnapshotPayloadContractTest {

    private static final jakarta.validation.ValidatorFactory VALIDATOR_FACTORY =
            Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = VALIDATOR_FACTORY.getValidator();

    @AfterAll
    static void closeValidatorFactory() {
        VALIDATOR_FACTORY.close();
    }

    @Test
    void acceptsAnEmptyCompleteSnapshotForAScopeWithNoActiveGrants() {
        var snapshot = snapshot(List.of());

        assertThat(VALIDATOR.validate(snapshot)).isEmpty();
    }

    @Test
    void rejectsSnapshotExpiryThatDoesNotFollowIssueTime() {
        var snapshot = new AccessSnapshotPayloadDTO(UUID.randomUUID(), "school-a", "north-gate", 1,
                Instant.parse("2026-12-08T12:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"), List.of());

        assertThat(VALIDATOR.validate(snapshot))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains("validTimeWindow");
    }

    @Test
    void validatesGrantTimeWindowsInsideASnapshot() {
        var grant = new AccessSnapshotGrantDTO("school-personnel-master", 1, "subject-1", "grant-1",
                Instant.parse("2026-12-09T12:00:00Z"), Instant.parse("2026-12-08T12:00:00Z"));

        assertThat(VALIDATOR.validate(snapshot(List.of(grant))))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains("grants[0].validTimeWindow");
    }

    @Test
    void rejectsSignedSnapshotsWithoutKeyOrAlgorithmIdentity() {
        var signed = new SignedAccessSnapshotVO(snapshot(List.of()), "SHA-256", "a".repeat(64), " ",
                "bad algorithm", "+++ ");

        assertThat(VALIDATOR.validate(signed))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains("keyId", "signatureAlgorithm", "signature");
    }

    @Test
    void serializesOnlyDeclaredContractFields() throws Exception {
        var mapper = JsonMapper.builder().build();
        var grant = new AccessSnapshotGrantDTO("school-personnel-master", 4, "subject-1", "grant-1",
                Instant.parse("2026-12-08T12:00:00Z"), Instant.parse("2026-12-09T12:00:00Z"));
        var json = mapper.readTree(mapper.writeValueAsString(snapshot(List.of(grant))));

        assertThat(json.has("validTimeWindow")).isFalse();
        assertThat(json.has("sourceRevision")).isFalse();
        assertThat(json.path("grants").get(0).has("validTimeWindow")).isFalse();
        assertThat(json.path("grants").get(0).path("sourceRevision").asLong()).isEqualTo(4);
    }

    @Test
    void snapshotDoesNotRetainAMutableGrantList() {
        AccessSnapshotGrantDTO grant = new AccessSnapshotGrantDTO("school-personnel-master", 4, "subject-1",
                "grant-1", Instant.parse("2026-12-08T12:00:00Z"), Instant.parse("2026-12-09T12:00:00Z"));
        List<AccessSnapshotGrantDTO> mutableGrants = new ArrayList<>(List.of(grant));
        AccessSnapshotPayloadDTO snapshot = snapshot(mutableGrants);

        mutableGrants.clear();

        assertThat(snapshot.grants()).containsExactly(grant);
        assertThatThrownBy(() -> snapshot.grants().add(grant))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private static AccessSnapshotPayloadDTO snapshot(List<AccessSnapshotGrantDTO> grants) {
        return new AccessSnapshotPayloadDTO(UUID.randomUUID(), "school-a", "north-gate", 1,
                Instant.parse("2026-12-08T12:00:00Z"), Instant.parse("2026-12-09T12:00:00Z"), grants);
    }
}
