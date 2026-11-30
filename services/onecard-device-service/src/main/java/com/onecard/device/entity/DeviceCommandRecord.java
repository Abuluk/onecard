package com.onecard.device.entity;

import com.onecard.device.api.dto.DeviceCommandAckResult;
import com.onecard.device.api.dto.DeviceCommandStatus;
import java.time.Instant;
import java.util.UUID;

public record DeviceCommandRecord(
        String tenantId,
        String terminalId,
        UUID commandId,
        String idempotencyKey,
        String commandType,
        long commandVersion,
        Long expectedShadowVersion,
        Instant expiresAt,
        String payloadDigest,
        String payloadJson,
        DeviceCommandStatus status,
        String createdBy,
        String requestDigest,
        DeviceCommandAckResult acknowledgementResult,
        String acknowledgementDigest,
        String acknowledgementPayloadJson,
        Instant deviceReportedAt,
        int deliveryAttempts,
        Instant nextDeliveryAt,
        Instant deliveryLeaseUntil,
        Instant createdAt,
        Instant updatedAt) {
}
