package com.onecard.access.entity;

import java.time.Instant;
import java.util.UUID;

public record AccessSnapshotDeliveryAuditEvent(
        UUID eventId,
        String tenantId,
        String doorId,
        UUID deliveryId,
        long sequence,
        String eventSource,
        String actorRef,
        String eventType,
        Instant occurredAt,
        String payloadJson,
        String payloadHash,
        String previousHash,
        String eventHash) {
}
