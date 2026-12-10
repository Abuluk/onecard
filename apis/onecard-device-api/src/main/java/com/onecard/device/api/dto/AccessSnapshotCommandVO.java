package com.onecard.device.api.dto;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record AccessSnapshotCommandVO(
        UUID commandId,
        String tenantId,
        String terminalId,
        long commandVersion,
        DeviceCommandStatus status,
        DeviceCommandAckResult acknowledgementResult,
        String payloadDigest,
        String acknowledgementDigest,
        JsonNode acknowledgementPayload,
        int deliveryAttempts,
        Instant expiresAt,
        Instant updatedAt) {
}
