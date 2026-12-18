package com.onecard.payment.vo;

import com.onecard.payment.api.dto.PaymentCreditCurrency;
import java.time.Instant;
import java.util.UUID;

public record AdminRefundablePaymentVO(
        UUID paymentId,
        UUID accountId,
        String channelId,
        String merchantOrderNo,
        String amount,
        String refundableAmount,
        PaymentCreditCurrency currency,
        Instant createdAt) {
}
