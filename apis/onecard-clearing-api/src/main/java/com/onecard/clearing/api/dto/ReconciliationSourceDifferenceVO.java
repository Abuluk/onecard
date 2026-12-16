package com.onecard.clearing.api.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record ReconciliationSourceDifferenceVO(
        String operationId,
        String recordType,
        UUID accountId,
        UUID transactionJournalId,
        UUID accountJournalId,
        BigDecimal transactionAmount,
        BigDecimal accountAmount,
        String currency,
        String differenceCode,
        String tenantId,
        String terminalId,
        Long localSequence,
        UUID messageId) {
}
