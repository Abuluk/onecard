package com.onecard.device.entity;

import java.time.Instant;

public record DeviceCommandDeliveryRecord(
        int attemptNumber,
        String deliveryStatus,
        Instant leaseUntil,
        String responseDigest,
        String failureType,
        Instant createdAt,
        Instant updatedAt) {
}
