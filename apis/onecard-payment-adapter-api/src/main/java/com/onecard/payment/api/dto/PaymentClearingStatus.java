package com.onecard.payment.api.dto;

public enum PaymentClearingStatus {
    UNMATCHED,
    MATCHED,
    DIFFERENCE,
    SETTLEMENT_PENDING,
    SETTLED,
    MANUAL_REVIEW
}
