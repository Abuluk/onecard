package com.onecard.payment.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PaymentReconciliationSnapshotPageVO(
        List<PaymentReconciliationSnapshotVO> items,
        UUID nextPaymentId,
        boolean hasMore,
        Instant snapshotAt,
        Instant completeThrough,
        boolean complete) {

    public PaymentReconciliationSnapshotPageVO {
        items = List.copyOf(items);
    }
}
