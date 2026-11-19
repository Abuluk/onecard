package com.onecard.risk.api.dto;

import java.time.Instant;
import java.util.UUID;

public record BlacklistEntryVO(UUID entryId, BlacklistSubjectType subjectType, UUID subjectId,
        Instant activeFrom, Instant activeUntil, Instant revokedAt, String actorId, String reason) {
}
