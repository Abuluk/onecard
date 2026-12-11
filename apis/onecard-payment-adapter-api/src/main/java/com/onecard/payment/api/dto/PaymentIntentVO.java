package com.onecard.payment.api.dto;

import java.time.Instant;
import java.util.UUID;

public record PaymentIntentVO(
        UUID paymentId,
        String operationId,
        UUID accountId,
        String amount,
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
        Instant createdAt,
        Instant updatedAt) {
}
