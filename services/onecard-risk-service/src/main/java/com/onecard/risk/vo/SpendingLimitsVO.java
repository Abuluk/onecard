package com.onecard.risk.vo;

import java.time.LocalDate;

public record SpendingLimitsVO(long versionId, LocalDate businessDate,
        String accountSingle, String accountDaily, String cardSingle, String cardDaily,
        String usedToday, String reservedToday, String remainingToday) { }
