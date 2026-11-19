package com.onecard.risk.api.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record RiskRuleVersionVO(
        long versionId,
        Long previousVersionId,
        BigDecimal accountSingle,
        BigDecimal accountDaily,
        long accountCount,
        BigDecimal cardSingle,
        BigDecimal cardDaily,
        long cardCount,
        String actorId,
        String changeReason,
        Instant createdAt,
        boolean active) {
}
