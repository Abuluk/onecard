package com.onecard.clearing.entity;

import java.time.Instant;
import java.util.UUID;

public record ReconciliationImport(UUID importId, String channelId, String batchId, String objectRef,
        String objectSha256, Integer rowCount, String ruleVersion, String status, int matchedCount,
        int differenceCount, Instant from, Instant to, Instant createdAt) {
}
