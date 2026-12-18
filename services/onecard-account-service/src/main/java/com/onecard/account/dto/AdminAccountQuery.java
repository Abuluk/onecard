package com.onecard.account.dto;

import com.onecard.account.api.dto.AccountStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record AdminAccountQuery(
        @Size(max = 128) String search,
        AccountStatus status,
        @Min(0) @Max(100_000) int page,
        @Min(1) @Max(100) int size) {

    public AdminAccountQuery {
        if (size == 0) size = 20;
    }
}
