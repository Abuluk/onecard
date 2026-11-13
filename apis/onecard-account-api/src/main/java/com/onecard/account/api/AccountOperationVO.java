package com.onecard.account.api;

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
