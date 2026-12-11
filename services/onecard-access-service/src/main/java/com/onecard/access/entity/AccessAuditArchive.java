package com.onecard.access.entity;

import java.time.Instant;
import java.util.UUID;

public record AccessAuditArchive(UUID archiveId, String tenantId, String requestedBy, Instant rangeStart, Instant rangeEnd,
        int recordCount, String contentDigest, String objectKey, String objectVersionId, Instant retainUntil,
        Instant createdAt) {
}
