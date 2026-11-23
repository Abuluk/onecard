package com.onecard.payment.entity;

import com.onecard.payment.api.dto.PaymentCreditCurrency;
import java.math.BigDecimal;
import java.util.UUID;

public record PaymentCredit(String operationId, UUID accountId, BigDecimal amount, PaymentCreditCurrency currency,
        String sourceType, String sourceRef, State state, UUID accountJournalId, String transactionState) {
    public enum State {
        PENDING,
        TRANSACTION_UNKNOWN,
        ACCOUNT_UNKNOWN,
        ACCOUNT_POSTED,
        COMPLETED
    }
}
