package com.onecard.access.service;

import com.onecard.access.api.dto.AccessSnapshotPayloadDTO;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessSnapshotFreshnessServiceTest {

    @Test
    void considersTheIssueTimeInclusive() {
        Instant issuedAt = Instant.parse("2026-12-08T10:00:00Z");
        Instant expiresAt = Instant.parse("2026-12-09T10:00:00Z");

        var status = evaluate(issuedAt, expiresAt, issuedAt);

        assertThat(status).isEqualTo(AccessSnapshotFreshnessService.Status.CURRENT);
    }

    @Test
    void reportsSnapshotsAsNotYetValidBeforeTheirIssueTime() {
        var status = evaluate(
                Instant.parse("2026-12-08T10:00:00Z"),
                Instant.parse("2026-12-09T10:00:00Z"),
                Instant.parse("2026-12-08T09:59:59Z"));

        assertThat(status).isEqualTo(AccessSnapshotFreshnessService.Status.NOT_YET_VALID);
    }

    @Test
    void considersTheExpiryTimeExclusive() {
        var status = evaluate(
                Instant.parse("2026-12-08T10:00:00Z"),
                Instant.parse("2026-12-09T10:00:00Z"),
                Instant.parse("2026-12-09T10:00:00Z"));

        assertThat(status).isEqualTo(AccessSnapshotFreshnessService.Status.EXPIRED);
    }

    @Test
    void rejectsAnExpiryThatDoesNotFollowTheIssueTime() {
        Instant issuedAt = Instant.parse("2026-12-08T10:00:00Z");

        assertThatThrownBy(() -> evaluate(issuedAt, issuedAt, issuedAt))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expire after issuance");
    }

    private static AccessSnapshotFreshnessService.Status evaluate(Instant issuedAt, Instant expiresAt,
            Instant now) {
        AccessSnapshotPayloadDTO snapshot = new AccessSnapshotPayloadDTO(UUID.randomUUID(), "school-a",
                "north-gate", 1, issuedAt, expiresAt, List.of());
        AccessSnapshotFreshnessService service = new AccessSnapshotFreshnessService(
                Clock.fixed(now, ZoneOffset.UTC));
        return service.evaluate(snapshot);
    }
}
