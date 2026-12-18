package com.onecard.account.vo;

import java.time.Instant;
import java.util.UUID;

public record AdminAuditRecordVO(
        UUID auditId,
        String operationId,
        String actor,
        String action,
        String entityType,
        UUID entityId,
        String reason,
        String outcome,
        String traceId,
        Instant occurredAt) {
}
