package com.onecard.payment.vo;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import java.time.Instant;
import java.util.UUID;

public record AdminPaymentRefundVO(
        UUID refundId,
        UUID paymentId,
        UUID accountId,
        String channelId,
        String merchantOrderNo,
        String refundRequestNo,
        String amount,
        PaymentCreditCurrency currency,
        PaymentRefundStatus refundStatus,
        PaymentAccountStatus accountStatus,
        String channelRefundNo,
        String failureCode,
        String reason,
        Instant createdAt,
        Instant updatedAt) {
}
