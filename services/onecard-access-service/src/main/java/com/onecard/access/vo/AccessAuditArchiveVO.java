package com.onecard.access.vo;

import com.onecard.access.entity.AccessAuditArchive;

import java.time.Instant;
import java.util.UUID;

public record AccessAuditArchiveVO(
        UUID archiveId,
        String tenantId,
        String requestedBy,
        Instant rangeStart,
        Instant rangeEnd,
        int recordCount,
        String contentDigest,
        Instant retainUntil,
        Instant createdAt) {

    public static AccessAuditArchiveVO from(AccessAuditArchive archive) {
        return new AccessAuditArchiveVO(archive.archiveId(), archive.tenantId(), archive.requestedBy(),
                archive.rangeStart(), archive.rangeEnd(), archive.recordCount(), archive.contentDigest(),
                archive.retainUntil(), archive.createdAt());
    }
}
