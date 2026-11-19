package com.onecard.risk.api.dto;

import java.time.Instant;

public record RiskDecisionVO(
        String operationId,
        RiskDecision decision,
        String reason,
        long ruleVersion,
        Instant transactionTime,
        boolean usageReserved) {
}
