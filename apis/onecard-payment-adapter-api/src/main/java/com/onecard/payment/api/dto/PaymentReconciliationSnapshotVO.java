package com.onecard.payment.api.dto;

import java.util.List;
import java.util.UUID;
import java.time.Instant;

public record PaymentReconciliationSnapshotVO(
        UUID paymentId,
        String operationId,
        String merchantOrderNo,
        String channelOrderNo,
        String amount,
        Instant paymentCompletedAt,
        PaymentPlatformStatus platformStatus,
        PaymentAccountStatus accountStatus,
        UUID accountJournalId,
        List<PaymentReconciliationRefundVO> refunds) {
}
