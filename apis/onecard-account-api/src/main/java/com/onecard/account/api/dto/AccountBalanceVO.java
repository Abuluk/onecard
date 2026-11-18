package com.onecard.account.api.dto;

import java.util.UUID;

public record AccountBalanceVO(
        UUID accountId,
        CurrencyCode currency,
        String bookBalance,
        String availableBalance,
        String reservedBalance) {
}
