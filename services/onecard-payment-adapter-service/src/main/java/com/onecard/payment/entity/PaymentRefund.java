package com.onecard.payment.entity;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentRefund(
        UUID refundId,
        UUID paymentId,
        String refundRequestNo,
        BigDecimal amount,
        PaymentCreditCurrency currency,
        PaymentRefundStatus refundStatus,
        PaymentAccountStatus accountStatus,
        String channelRefundNo,
        String failureCode,
        String reason,
        Instant createdAt,
        Instant updatedAt, boolean closureRefund) {
    public PaymentRefund(UUID refundId, UUID paymentId, String refundRequestNo, BigDecimal amount,
            PaymentCreditCurrency currency, PaymentRefundStatus refundStatus, PaymentAccountStatus accountStatus,
            String channelRefundNo, String failureCode, String reason, Instant createdAt, Instant updatedAt) {
        this(refundId, paymentId, refundRequestNo, amount, currency, refundStatus, accountStatus, channelRefundNo,
                failureCode, reason, createdAt, updatedAt, false);
    }
}
