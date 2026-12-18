package com.onecard.transaction.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record TransactionHistoryQuery(
        @Min(0) @Max(100_000) int page,
        @Min(1) @Max(100) int size) {

    public TransactionHistoryQuery {
        if (size == 0) size = 20;
    }
}
