package com.onecard.access.entity;

import java.time.Instant;

public record AccessSecurityAuditEvent(
        String tenantId,
        String eventId,
        String sourceId,
        String actorId,
        AccessAuditEventType eventType,
        String outcome,
        String doorId,
        String scopeRef,
        String subjectRef,
        Long snapshotVersion,
        String reasonCode,
        Instant occurredAt,
        Instant receivedAt,
        String payloadHash,
        String eventHash) {
}
