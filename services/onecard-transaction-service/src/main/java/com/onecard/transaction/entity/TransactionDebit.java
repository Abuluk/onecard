package com.onecard.transaction.entity;

import com.onecard.account.api.dto.CurrencyCode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransactionDebit(String operationId, UUID accountId, UUID cardId, BigDecimal amount,
        CurrencyCode currency, String sourceType, String sourceRef, Instant occurredAt, State state, UUID journalId,
        String riskReason) {
    public enum State {
        RISK_PENDING, DEBIT_PENDING, DEBIT_UNKNOWN, POSTED_PENDING_CONFIRMATION, COMPLETED, REJECTED, NEED_REVIEW
    }
}
