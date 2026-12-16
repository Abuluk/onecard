package com.onecard.account.api.dto;

import java.math.BigDecimal;

public record AccountJournalLineVO(
        short lineNo,
        String ledgerAccountType,
        String controlKey,
        CurrencyCode currency,
        BigDecimal debitAmount,
        BigDecimal creditAmount) {
}
