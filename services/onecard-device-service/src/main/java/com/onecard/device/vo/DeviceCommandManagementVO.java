package com.onecard.device.vo;

import com.onecard.device.api.dto.DeviceCommandStatus;

import java.time.Instant;
import java.util.UUID;

public record DeviceCommandManagementVO(
        UUID commandId,
        String tenantId,
        String terminalId,
        String commandType,
        long commandVersion,
        Long expectedShadowVersion,
        Instant expiresAt,
        String payloadDigest,
        DeviceCommandStatus status,
        Instant createdAt,
        Instant updatedAt) {
}
