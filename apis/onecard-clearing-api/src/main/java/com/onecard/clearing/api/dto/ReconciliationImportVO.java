package com.onecard.clearing.api.dto;

import java.time.Instant;
import java.util.UUID;

public record ReconciliationImportVO(
        UUID importId,
        String channelId,
        String batchId,
        String objectRef,
        String objectSha256,
        Integer rowCount,
        String ruleVersion,
        String status,
        Instant from,
        Instant to,
        Instant createdAt) {
}
