package com.onecard.payment.api.dto;

public enum PaymentRefundStatus {
    NOT_REQUESTED,
    REFUND_REQUESTED,
    REFUND_SUBMITTED,
    REFUND_PENDING,
    REFUND_SUCCEEDED,
    REFUND_FAILED,
    REFUND_UNKNOWN,
    REVERSED
}
