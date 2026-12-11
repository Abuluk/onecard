package com.onecard.device.api.dto;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record AccessSigningKeyRotationCommandVO(
        UUID commandId,
        String tenantId,
        String terminalId,
        long commandVersion,
        DeviceCommandStatus status,
        DeviceCommandAckResult acknowledgementResult,
        JsonNode acknowledgementPayload,
        Instant expiresAt,
        Instant updatedAt) {
}
