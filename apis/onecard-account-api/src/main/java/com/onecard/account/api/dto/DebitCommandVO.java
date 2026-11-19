package com.onecard.account.api.dto;

import java.util.UUID;

public record DebitCommandVO(String operationId, UUID accountId, String amount, CurrencyCode currency,
        DebitCommandStatus status, String reason, UUID journalId) {
}
