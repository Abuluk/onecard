package com.onecard.account.vo;

public record AdminAccountSummaryVO(
        long totalAccounts,
        long activeAccounts,
        long frozenAccounts,
        long closedAccounts,
        String totalAvailableBalance) {
}
