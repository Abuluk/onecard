package com.onecard.account.vo;

import com.onecard.account.api.dto.AccountStatus;
import com.onecard.account.api.dto.CurrencyCode;
import java.time.Instant;
import java.util.UUID;

public record AdminAccountVO(
        UUID accountId,
        String subjectSource,
        String subjectRef,
        AccountStatus status,
        CurrencyCode currency,
        String bookBalance,
        String availableBalance,
        String reservedBalance,
        int cardCount,
        Instant createdAt) {
}
