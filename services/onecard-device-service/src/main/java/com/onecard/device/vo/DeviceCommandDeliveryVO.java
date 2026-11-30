package com.onecard.device.vo;

import java.time.Instant;

public record DeviceCommandDeliveryVO(
        int attemptNumber,
        String deliveryStatus,
        Instant leaseUntil,
        String responseDigest,
        String failureType,
        Instant createdAt,
        Instant updatedAt) {
}
