package com.onecard.clearing.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;

public record VoucherSettlementBatchQuery(
        LocalDate businessDay,
        int page,
        @Min(1) @Max(100) int size) {
    public VoucherSettlementBatchQuery {
        if (page < 0) page = 0;
        if (size == 0) size = 20;
    }
}
