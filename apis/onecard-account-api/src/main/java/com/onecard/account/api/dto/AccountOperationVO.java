package com.onecard.account.api.dto;

import java.util.UUID;

public record AccountOperationVO(
        String operationId,
        UUID accountId,
        AccountOperationType operationType,
        OperationStatus status,
        String amount,
        CurrencyCode currency,
        UUID journalId) {
}
