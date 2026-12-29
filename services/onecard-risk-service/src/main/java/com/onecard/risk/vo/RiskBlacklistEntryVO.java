package com.onecard.risk.vo;

import com.onecard.risk.api.dto.BlacklistEntryVO;
import com.onecard.risk.api.dto.BlacklistSubjectType;
import java.time.Instant;
import java.util.UUID;

public record RiskBlacklistEntryVO(UUID entryId, BlacklistSubjectType subjectType, UUID subjectId,
        Instant activeFrom, Instant activeUntil, Instant revokedAt, String actorId, String reason, Status status) {
    public enum Status { SCHEDULED, ACTIVE, EXPIRED, REVOKED }

    public static RiskBlacklistEntryVO from(BlacklistEntryVO value, Instant now) {
        Status state;
        if (value.revokedAt() != null) state = Status.REVOKED;
        else if (now.isBefore(value.activeFrom())) state = Status.SCHEDULED;
        else if (value.activeUntil() != null && !now.isBefore(value.activeUntil())) state = Status.EXPIRED;
        else state = Status.ACTIVE;
        return new RiskBlacklistEntryVO(value.entryId(), value.subjectType(), value.subjectId(), value.activeFrom(),
                value.activeUntil(), value.revokedAt(), value.actorId(), value.reason(), state);
    }
}
