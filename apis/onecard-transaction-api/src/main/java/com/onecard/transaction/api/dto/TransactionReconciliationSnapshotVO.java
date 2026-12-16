package com.onecard.transaction.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransactionReconciliationSnapshotVO(
        TransactionReconciliationType recordType,
        String operationId,
        UUID accountId,
        UUID cardId,
        BigDecimal amount,
        TransactionCurrencyCode currency,
        String sourceType,
        String sourceRef,
        String state,
        UUID journalId,
        Instant occurredAt,
        Instant createdAt,
        String tenantId,
        String terminalId,
        Long localSequence,
        UUID reservationId,
        UUID messageId,
        String reservationReleaseOperationId) {
}
