package com.onecard.access.vo;

import com.onecard.access.entity.AccessSecurityAuditEvent;

import java.time.Instant;

public record AccessSecurityAuditEventVO(
        String eventId,
        String sourceId,
        String actorId,
        String eventType,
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

    public static AccessSecurityAuditEventVO from(AccessSecurityAuditEvent event) {
        return new AccessSecurityAuditEventVO(event.eventId(), event.sourceId(), event.actorId(),
                event.eventType().name(), event.outcome(), event.doorId(), event.scopeRef(), event.subjectRef(),
                event.snapshotVersion(), event.reasonCode(), event.credentialRef(), event.usedAt(), event.occurredAt(),
                event.receivedAt(), event.payloadHash(), event.eventHash());
    }
}
