package com.onecard.account.vo;

import com.onecard.account.api.dto.CurrencyCode;

public record AccountBalanceSummaryVO(
        CurrencyCode currency,
        String bookBalance,
        String availableBalance,
        String reservedBalance) {
}
