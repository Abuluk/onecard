package com.onecard.payment.vo;

import java.time.Instant;
import java.util.UUID;

public record PaymentAdminAuditRecordVO(
        UUID auditId,
        String operationId,
        String actor,
        String action,
        String entityType,
        String entityId,
        String reason,
        String outcome,
        String traceId,
        Instant occurredAt) {
}
