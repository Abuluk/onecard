package com.onecard.account.api.dto;

import java.util.UUID;

public record AccountVO(
        UUID accountId,
        String subjectSource,
        String subjectRef,
        AccountStatus status,
        CurrencyCode currency) {
}
