package com.onecard.payment.api.dto;

import java.time.Instant;
import java.util.UUID;

public record PaymentReconciliationRefundVO(
        UUID refundId,
        String refundRequestNo,
        String amount,
        PaymentRefundStatus refundStatus,
        PaymentAccountStatus accountStatus,
        Instant updatedAt) {
}
