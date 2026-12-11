package com.onecard.payment.entity;

import com.onecard.payment.api.dto.PaymentCallbackEventType;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentCallbackEvent(
        UUID callbackId,
        String channelId,
        String eventId,
        PaymentCallbackEventType eventType,
        String channelOrderNo,
        UUID paymentId,
        UUID refundId,
        BigDecimal amount,
        PaymentCreditCurrency currency,
        String outcome,
        String payloadDigest,
        String callbackNonce,
        String signatureStatus,
        String processingStatus,
        Instant receivedAt,
        Instant updatedAt) {
}
