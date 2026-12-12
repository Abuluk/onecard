package com.onecard.clearing.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AlipayTradeBillRow(
        int lineNumber,
        String providerTradeNo,
        String merchantOrderNo,
        String businessType,
        BigDecimal orderAmount,
        BigDecimal serviceFee,
        String refundRequestNo,
        LocalDateTime completedAt) {
}
