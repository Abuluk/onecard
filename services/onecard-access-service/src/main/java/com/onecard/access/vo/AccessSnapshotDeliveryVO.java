package com.onecard.access.vo;

import com.onecard.access.entity.AccessSnapshotDelivery;
import com.onecard.access.entity.AccessSnapshotDeliveryStatus;

import java.time.Instant;
import java.util.UUID;

public record AccessSnapshotDeliveryVO(
        UUID deliveryId,
        String doorId,
        UUID snapshotId,
        long snapshotVersion,
        String snapshotDigest,
        AccessSnapshotDeliveryStatus status,
        UUID deviceCommandId,
        Long deviceCommandVersion,
        int deliveryAttempts,
        Instant expiresAt,
        Instant updatedAt,
        String lastErrorCode) {

    public static AccessSnapshotDeliveryVO from(AccessSnapshotDelivery delivery) {
        return new AccessSnapshotDeliveryVO(delivery.deliveryId(), delivery.doorId(), delivery.snapshotId(),
                delivery.snapshotVersion(), delivery.snapshotDigest(), delivery.status(), delivery.deviceCommandId(),
                delivery.deviceCommandVersion(), delivery.deliveryAttempts(), delivery.expiresAt(),
                delivery.updatedAt(), delivery.lastErrorCode());
    }
}
