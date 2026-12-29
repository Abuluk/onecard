package com.onecard.clearing.vo;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record VoucherSettlementBatchVO(
        UUID batchId,
        String operationId,
        LocalDate businessDay,
        int revision,
        UUID supersedesBatchId,
        Instant snapshotAt,
        int sourceCount,
        String sourceSha256,
        int merchantCount,
        String totalPurchaseAmount,
        String totalVoucherAmount,
        String totalAccountAmount,
        String totalPaidAmount,
        String status,
        String createdBy,
        String recheckReason,
        Instant createdAt) {
}
