package com.onecard.device.entity;

import java.util.UUID;

public record DeviceOutboxState(
        UUID eventId,
        String tenantId,
        String terminalId,
        String deliveryStatus,
        int attempts,
        String lastError) {
}
