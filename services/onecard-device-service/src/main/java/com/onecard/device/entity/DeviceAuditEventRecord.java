package com.onecard.device.entity;

import java.time.Instant;
import java.util.UUID;

public record DeviceAuditEventRecord(
        UUID auditEventId,
        String tenantId,
        String terminalId,
        String actorClientId,
        String action,
        String outcome,
        String traceId,
        String details,
        Instant createdAt) {
}
