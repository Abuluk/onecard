package com.onecard.transaction.vo;

import java.time.Instant;

public record TransactionHistoryItemVO(
        String operationId,
        Instant occurredAt,
        String sourceType,
        String amount,
        String currency,
        String status) {
}
