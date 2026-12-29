package com.onecard.clearing.vo;

import java.time.Instant;
import java.util.UUID;

public record ClearingAdminAuditRecordVO(UUID auditId, String operationId, String actorSubject, String action,
        String entityType, String entityId, String reason, String outcome, String approverSubject,
        String approverComment, Instant occurredAt) {
}
