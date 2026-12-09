package com.onecard.access.service;

import com.onecard.access.api.dto.AccessSnapshotPayloadDTO;
import com.onecard.access.mapper.AccessPermissionMapper;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@Service
public class AccessSnapshotBuilder {

    private final AccessPermissionMapper permissionMapper;
    private final Clock clock;

    public AccessSnapshotBuilder(AccessPermissionMapper permissionMapper, Clock clock) {
        this.permissionMapper = permissionMapper;
        this.clock = clock;
    }

    public AccessSnapshotPayloadDTO build(String tenantId, String scopeRef, long version,
            Duration maximumOfflineValidity) {
        Objects.requireNonNull(maximumOfflineValidity);
        if (tenantId == null || tenantId.isBlank() || scopeRef == null || scopeRef.isBlank() || version < 1
                || maximumOfflineValidity.isZero() || maximumOfflineValidity.isNegative()) {
            throw new IllegalArgumentException("Snapshot scope, version, and positive validity are required");
        }

        Instant issuedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant expiresAt = issuedAt.plus(maximumOfflineValidity).truncatedTo(ChronoUnit.MICROS);
        if (!expiresAt.isAfter(issuedAt)) {
            throw new IllegalArgumentException("Snapshot expiry must follow issuance");
        }
        return new AccessSnapshotPayloadDTO(UUID.randomUUID(), tenantId, scopeRef, version, issuedAt, expiresAt,
                permissionMapper.findSnapshotGrants(tenantId, scopeRef, issuedAt, expiresAt));
    }
}
