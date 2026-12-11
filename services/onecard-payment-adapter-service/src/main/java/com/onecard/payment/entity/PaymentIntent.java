package com.onecard.payment.entity;

import com.onecard.payment.api.dto.PaymentAccountStatus;
import com.onecard.payment.api.dto.PaymentChannelStatus;
import com.onecard.payment.api.dto.PaymentClearingStatus;
import com.onecard.payment.api.dto.PaymentCreditCurrency;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.api.dto.PaymentRefundStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentIntent(
        UUID paymentId,
        String operationId,
        UUID accountId,
        BigDecimal amount,
        PaymentCreditCurrency currency,
        String channelId,
        String merchantOrderNo,
        String channelOrderNo,
        PaymentPlatformStatus platformStatus,
        PaymentChannelStatus channelStatus,
        PaymentAccountStatus accountStatus,
        PaymentRefundStatus refundStatus,
        PaymentClearingStatus clearingStatus,
        UUID accountJournalId,
        String failureCode,
        String requestDigest,
        Instant expiresAt,
        Instant createdAt,
        Instant updatedAt,
        String paymentPayload) {

    public PaymentIntent(UUID paymentId, String operationId, UUID accountId, BigDecimal amount,
            PaymentCreditCurrency currency, String channelId, String merchantOrderNo, String channelOrderNo,
            PaymentPlatformStatus platformStatus, PaymentChannelStatus channelStatus,
            PaymentAccountStatus accountStatus, PaymentRefundStatus refundStatus,
            PaymentClearingStatus clearingStatus, UUID accountJournalId, String failureCode, String requestDigest,
            Instant expiresAt, Instant createdAt, Instant updatedAt) {
        this(paymentId, operationId, accountId, amount, currency, channelId, merchantOrderNo, channelOrderNo,
                platformStatus, channelStatus, accountStatus, refundStatus, clearingStatus, accountJournalId,
                failureCode, requestDigest, expiresAt, createdAt, updatedAt, null);
    }
}
