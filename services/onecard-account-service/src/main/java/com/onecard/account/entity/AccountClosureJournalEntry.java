package com.onecard.account.entity;

import java.math.BigDecimal;
import java.time.Instant;

public record AccountClosureJournalEntry(String operationId, String journalType, String originalOperationId,
        String sourceType, String sourceRef, BigDecimal amount, Instant postedAt) { }
