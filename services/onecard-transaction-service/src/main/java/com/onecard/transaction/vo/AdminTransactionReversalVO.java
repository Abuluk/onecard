package com.onecard.transaction.vo;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.OperationStatus;
import java.util.UUID;

public record AdminTransactionReversalVO(
        String operationId,
        UUID accountId,
        String amount,
        CurrencyCode currency,
        OperationStatus status,
        UUID journalId) {
}
