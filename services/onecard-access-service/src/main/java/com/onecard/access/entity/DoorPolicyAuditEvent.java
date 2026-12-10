package com.onecard.access.entity;

import java.time.Instant;
import java.util.UUID;

public record DoorPolicyAuditEvent(
        UUID eventId,
        String tenantId,
        DoorType doorType,
        String securityZone,
        long eventSequence,
        long policyVersion,
        String eventType,
        String actorId,
        Instant occurredAt,
        String payloadHash,
        String previousHash,
        String eventHash,
        String eventPayload) {
}
