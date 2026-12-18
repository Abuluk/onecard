package com.onecard.transaction.vo;

import com.onecard.account.api.dto.CurrencyCode;
import java.time.Instant;
import java.util.UUID;

public record AdminTransactionVO(
        String operationId,
        UUID accountId,
        UUID cardId,
        String amount,
        CurrencyCode currency,
        String sourceType,
        String sourceRef,
        Instant occurredAt,
        String status) {
}
