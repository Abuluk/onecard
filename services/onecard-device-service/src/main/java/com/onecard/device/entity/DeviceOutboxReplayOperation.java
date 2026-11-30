package com.onecard.device.entity;

import java.time.Instant;
import java.util.UUID;

public record DeviceOutboxReplayOperation(
        String tenantId,
        String terminalId,
        String idempotencyKey,
        UUID eventId,
        String actorClientId,
        int previousAttempts,
        Instant replayedAt) {
}
