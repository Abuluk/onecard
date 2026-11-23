package com.onecard.transaction.api.dto;

import java.util.UUID;

public record TransactionDebitVO(
        String operationId,
        String state,
        UUID journalId,
        String riskReason,
        String accountReason) {
}
