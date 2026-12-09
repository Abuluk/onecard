package com.onecard.access.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessSnapshotVersionPolicyTest {

    private final AccessSnapshotVersionPolicy policy = new AccessSnapshotVersionPolicy();

    @Test
    void appliesTheFirstSnapshotForAScope() {
        var candidate = new AccessSnapshotVersion("school-a", "north-gate", 1, "1".repeat(64));

        assertThat(policy.compare(null, candidate)).isEqualTo(AccessSnapshotVersionPolicy.Decision.APPLY);
    }

    @Test
    void appliesANewerCompleteSnapshotEvenWhenVersionsWereSkipped() {
        var current = new AccessSnapshotVersion("school-a", "north-gate", 2, "2".repeat(64));
        var candidate = new AccessSnapshotVersion("school-a", "north-gate", 5, "5".repeat(64));

        assertThat(policy.compare(current, candidate)).isEqualTo(AccessSnapshotVersionPolicy.Decision.APPLY);
    }

    @Test
    void treatsTheSameVersionAndDigestAsAnIdempotentRetry() {
        var current = new AccessSnapshotVersion("school-a", "north-gate", 5, "5".repeat(64));
        var candidate = new AccessSnapshotVersion("school-a", "north-gate", 5, "5".repeat(64));

        assertThat(policy.compare(current, candidate)).isEqualTo(AccessSnapshotVersionPolicy.Decision.DUPLICATE);
    }

    @Test
    void rejectsTheSameVersionWithDifferentContentAsAConflict() {
        var current = new AccessSnapshotVersion("school-a", "north-gate", 5, "5".repeat(64));
        var candidate = new AccessSnapshotVersion("school-a", "north-gate", 5, "a".repeat(64));

        assertThat(policy.compare(current, candidate)).isEqualTo(AccessSnapshotVersionPolicy.Decision.CONFLICT);
    }

    @Test
    void rejectsAnOlderSnapshotAsStale() {
        var current = new AccessSnapshotVersion("school-a", "north-gate", 5, "5".repeat(64));
        var candidate = new AccessSnapshotVersion("school-a", "north-gate", 4, "4".repeat(64));

        assertThat(policy.compare(current, candidate)).isEqualTo(AccessSnapshotVersionPolicy.Decision.STALE);
    }

    @Test
    void doesNotCompareVersionsAcrossDifferentScopes() {
        var current = new AccessSnapshotVersion("school-a", "north-gate", 5, "5".repeat(64));
        var candidate = new AccessSnapshotVersion("school-a", "south-gate", 6, "6".repeat(64));

        assertThatThrownBy(() -> policy.compare(current, candidate))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("same tenant and scope");
    }
}
