package com.onecard.clearing.api.dto;

public record ReconciliationDifferenceVO(
        Integer lineNumber,
        String businessType,
        String merchantOrderNo,
        String providerTradeNo,
        String differenceCode) {
}
