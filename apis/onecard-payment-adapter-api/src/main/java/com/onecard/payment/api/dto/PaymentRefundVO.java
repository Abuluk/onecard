package com.onecard.payment.api.dto;

import java.time.Instant;
import java.util.UUID;

public record PaymentRefundVO(
        UUID refundId,
        UUID paymentId,
        String refundRequestNo,
        String amount,
        PaymentCreditCurrency currency,
        PaymentRefundStatus refundStatus,
        PaymentAccountStatus accountStatus,
        String channelRefundNo,
        String failureCode,
        Instant createdAt,
        Instant updatedAt) {
}
