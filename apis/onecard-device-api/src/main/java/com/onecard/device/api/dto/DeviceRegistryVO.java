package com.onecard.device.api.dto;

import java.time.Instant;

public record DeviceRegistryVO(
        String tenantId,
        String terminalId,
        DeviceType deviceType,
        DeviceProtocol protocol,
        String certificateFingerprint,
        DeviceStatus status,
        Instant registeredAt,
        Instant updatedAt) {
}
