package com.onecard.transaction.entity;

import com.onecard.account.api.dto.CurrencyCode;
import java.math.BigDecimal;
import java.util.UUID;

public record TransactionCredit(String operationId, UUID accountId, BigDecimal amount, CurrencyCode currency,
        String sourceType, String sourceRef, State state, UUID journalId, String accountReason) {
    public enum State {
        CREDIT_PENDING, CREDIT_UNKNOWN, COMPLETED, REJECTED
    }
}
