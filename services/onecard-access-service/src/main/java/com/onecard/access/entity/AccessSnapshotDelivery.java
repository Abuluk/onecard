package com.onecard.access.entity;

import java.time.Instant;
import java.util.UUID;

public record AccessSnapshotDelivery(
        UUID deliveryId,
        String tenantId,
        String idempotencyKey,
        String requestHash,
        String doorId,
        String deviceId,
        String scopeRef,
        UUID snapshotId,
        long snapshotVersion,
        String snapshotDigest,
        String signedSnapshotJson,
        Instant expiresAt,
        AccessSnapshotDeliveryStatus status,
        UUID deviceCommandId,
        Long deviceCommandVersion,
        int deliveryAttempts,
        Instant nextAttemptAt,
        String lastErrorCode,
        Instant createdAt,
        Instant updatedAt) {
}
