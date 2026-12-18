package com.onecard.access.vo;

import com.onecard.access.entity.DoorType;
import com.onecard.access.entity.DoorPolicyAuditEvent;
import java.time.Instant;
import java.util.UUID;

public record DoorPolicyAuditRecordVO(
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

    public static DoorPolicyAuditRecordVO from(DoorPolicyAuditEvent event) {
        return new DoorPolicyAuditRecordVO(event.eventId(), event.tenantId(), event.doorType(), event.securityZone(),
                event.eventSequence(), event.policyVersion(), event.eventType(), event.actorId(), event.occurredAt(),
                event.payloadHash(), event.previousHash(), event.eventHash(), event.eventPayload());
    }
}
