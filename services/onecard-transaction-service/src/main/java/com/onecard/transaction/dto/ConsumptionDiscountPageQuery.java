package com.onecard.transaction.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record ConsumptionDiscountPageQuery(@Min(0) @Max(100000) Integer page, @Min(1) @Max(25) Integer size) {
    public ConsumptionDiscountPageQuery {
        if (page == null) page = 0;
        if (size == null) size = 5;
    }
}
