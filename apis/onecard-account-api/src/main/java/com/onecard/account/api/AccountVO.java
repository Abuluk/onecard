package com.onecard.account.api;

import java.util.UUID;

public record AccountVO(
        UUID accountId,
        String subjectSource,
        String subjectRef,
        AccountStatus status,
        CurrencyCode currency) {
}
