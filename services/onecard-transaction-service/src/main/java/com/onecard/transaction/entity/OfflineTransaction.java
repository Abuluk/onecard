package com.onecard.transaction.entity;

import com.onecard.account.api.dto.CurrencyCode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record OfflineTransaction(String operationId, String tenantId, String terminalId, long localSequence,
        UUID reservationId, UUID accountId, UUID cardId, BigDecimal amount, CurrencyCode currency, long tokenVersion,
        Instant occurredAt, State state, String riskReason) {
    public enum State {
        HOLD_PENDING, RISK_PENDING, ONLINE_PENDING, NEED_REVIEW, POSTED, COMPENSATING, COMPENSATED,
        RECONCILED, REJECTED_RECONCILED
    }
}
