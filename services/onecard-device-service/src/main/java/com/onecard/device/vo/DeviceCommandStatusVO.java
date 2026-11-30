package com.onecard.device.vo;

import com.onecard.device.api.dto.DeviceCommandStatus;

import java.time.Instant;
import java.util.UUID;

public record DeviceCommandStatusVO(
        UUID commandId,
        String tenantId,
        String terminalId,
        String commandType,
        long commandVersion,
        DeviceCommandStatus status,
        int deliveryAttempts,
        Instant expiresAt,
        Instant updatedAt) {
}
