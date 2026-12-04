package com.onecard.device.api.dto;

import java.time.Instant;
import java.util.UUID;

public record DeviceCommandAvailableEvent(
        UUID eventId,
        UUID messageId,
        String tenantId,
        String terminalId,
        UUID commandId,
        long commandVersion,
        Long expectedShadowVersion,
        Instant expiresAt,
        String payloadDigest,
        Instant occurredAt,
        int schemaVersion) {
}
