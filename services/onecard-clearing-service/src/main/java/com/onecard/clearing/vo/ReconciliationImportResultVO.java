package com.onecard.clearing.vo;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record ReconciliationImportResultVO(
        UUID importId,
        String channelId,
        String batchId,
        String objectRef,
        String objectSha256,
        Integer rowCount,
        String ruleVersion,
        String status,
        LocalDate businessDay,
        Instant from,
        Instant to,
        UUID recheckOfImportId,
        String recheckReason,
        int importRevision,
        Instant createdAt) {
}
