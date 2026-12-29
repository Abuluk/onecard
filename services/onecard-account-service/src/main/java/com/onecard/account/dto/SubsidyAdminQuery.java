package com.onecard.account.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record SubsidyAdminQuery(
        @Size(max = 128) String search,
        @Min(0) @Max(100_000) int page,
        @Min(1) @Max(100) int size) {

    public SubsidyAdminQuery {
        if (page < 0) page = 0;
        if (size == 0) size = 20;
    }
}
