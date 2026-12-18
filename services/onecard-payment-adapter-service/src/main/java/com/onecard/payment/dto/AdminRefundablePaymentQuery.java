package com.onecard.payment.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record AdminRefundablePaymentQuery(
        @Size(max = 128) String search,
        @Min(0) @Max(100_000) int page,
        @Min(1) @Max(100) int size) {

    public AdminRefundablePaymentQuery {
        if (size == 0) size = 20;
    }
}
