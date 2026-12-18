package com.onecard.payment.dto;

import com.onecard.payment.api.dto.PaymentRefundStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record AdminPaymentRefundQuery(
        PaymentRefundStatus status,
        @Min(0) @Max(100_000) int page,
        @Min(1) @Max(100) int size) {

    public AdminPaymentRefundQuery {
        if (size == 0) size = 20;
    }
}
