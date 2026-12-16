package com.onecard.account.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AccountJournalSnapshotVO(
        String operationId,
        UUID accountId,
        AccountOperationType operationType,
        OperationStatus status,
        String originalOperationId,
        String sourceType,
        String sourceRef,
        UUID journalId,
        BigDecimal amount,
        CurrencyCode currency,
        Instant createdAt,
        List<AccountJournalLineVO> lines) {

    public AccountJournalSnapshotVO {
        lines = List.copyOf(lines);
    }
}
