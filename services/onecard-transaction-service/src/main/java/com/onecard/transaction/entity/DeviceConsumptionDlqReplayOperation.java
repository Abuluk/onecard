package com.onecard.transaction.entity;

import java.time.Instant;
import java.util.UUID;

public record DeviceConsumptionDlqReplayOperation(
        String idempotencyKey,
        UUID messageId,
        String brokerMessageId,
        String sourceTopic,
        String payloadDigest,
        String actorClientId,
        String traceId,
        String replayStatus,
        int attempt,
        Instant leaseUntil,
        Instant completedAt,
        String failureType) {
}
