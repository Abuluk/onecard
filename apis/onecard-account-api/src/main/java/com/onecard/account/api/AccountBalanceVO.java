package com.onecard.account.api;

import java.util.UUID;

public record AccountBalanceVO(
        UUID accountId,
        CurrencyCode currency,
        String bookBalance,
        String availableBalance,
        String reservedBalance) {
}
