package com.onecard.device.api.dto;

import java.time.Instant;
import java.util.UUID;

public record DeviceStateChangedEvent(
        UUID eventId,
        UUID messageId,
        String tenantId,
        String terminalId,
        DeviceStateSignalType signalType,
        long stateVersion,
        String stateDigest,
        Instant occurredAt,
        int schemaVersion) {
}
