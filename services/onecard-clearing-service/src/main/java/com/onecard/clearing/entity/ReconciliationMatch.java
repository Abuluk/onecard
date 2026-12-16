package com.onecard.clearing.entity;

import java.math.BigDecimal;
import java.util.UUID;

public record ReconciliationMatch(
        int recordIndex,
        Integer sourceRowNumber,
        String businessType,
        String merchantOrderNo,
        String providerTradeNo,
        String refundRequestNo,
        BigDecimal providerAmount,
        BigDecimal serviceFee,
        String matchStatus,
        String differenceCode,
        UUID paymentId,
        UUID refundId,
        String accountOperationId) {
}
