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
        String credentialRef,
        Instant usedAt,
        Instant occurredAt,
        Instant receivedAt,
        String payloadHash,
        String eventHash) {

    public AccessSecurityAuditEvent(String tenantId, String eventId, String sourceId, String actorId,
            AccessAuditEventType eventType, String outcome, String doorId, String scopeRef, String subjectRef,
            Long snapshotVersion, String reasonCode, Instant occurredAt, Instant receivedAt, String payloadHash,
            String eventHash) {
        this(tenantId, eventId, sourceId, actorId, eventType, outcome, doorId, scopeRef, subjectRef,
                snapshotVersion, reasonCode, null, null, occurredAt, receivedAt, payloadHash, eventHash);
    }
}
