package com.onecard.device.vo;

import java.time.Instant;
import java.util.UUID;

public record DeviceAuditEventVO(
        UUID auditEventId,
        String tenantId,
        String terminalId,
        String actorClientId,
        String action,
        String outcome,
        String traceId,
        String referenceType,
        String referenceId,
        String reasonCode,
        Long localSeqNo,
        Instant createdAt) {
}
