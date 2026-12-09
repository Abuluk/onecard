package com.onecard.access.service;

import com.onecard.access.api.dto.AccessSnapshotPayloadDTO;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

@Service
public final class AccessSnapshotFreshnessService {

    private final Clock clock;

    public AccessSnapshotFreshnessService(Clock clock) {
        this.clock = Objects.requireNonNull(clock);
    }

    public Status evaluate(AccessSnapshotPayloadDTO snapshot) {
        return evaluate(snapshot, clock.instant());
    }

    public Status evaluate(AccessSnapshotPayloadDTO snapshot, Instant evaluatedAt) {
        Objects.requireNonNull(snapshot);
        Objects.requireNonNull(evaluatedAt);
        if (snapshot.issuedAt() == null || snapshot.expiresAt() == null) {
            throw new IllegalArgumentException("Snapshot issue and expiry times are required");
        }
        if (!snapshot.expiresAt().isAfter(snapshot.issuedAt())) {
            throw new IllegalArgumentException("Snapshot must expire after issuance");
        }
        if (evaluatedAt.isBefore(snapshot.issuedAt())) {
            return Status.NOT_YET_VALID;
        }
        if (!evaluatedAt.isBefore(snapshot.expiresAt())) {
            return Status.EXPIRED;
        }
        return Status.CURRENT;
    }

    public enum Status {
        NOT_YET_VALID,
        CURRENT,
        EXPIRED
    }
}
