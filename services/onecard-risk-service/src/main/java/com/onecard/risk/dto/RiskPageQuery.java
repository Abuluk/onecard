package com.onecard.risk.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record RiskPageQuery(@Min(0) @Max(100_000) Integer page, @Min(1) @Max(100) Integer size) {
    public RiskPageQuery {
        page = page == null ? 0 : page;
        size = size == null ? 20 : size;
    }
}
