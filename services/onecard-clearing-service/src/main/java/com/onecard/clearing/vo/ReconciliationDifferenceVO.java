package com.onecard.clearing.vo;

import java.math.BigDecimal;
import java.util.UUID;

public record ReconciliationDifferenceVO(
        UUID differenceId,
        String recordType,
        String operationId,
        Integer sourceRowNumber,
        String businessType,
        String merchantOrderNo,
        String providerTradeNo,
        String refundRequestNo,
        BigDecimal providerAmount,
        BigDecimal serviceFee,
        UUID paymentId,
        UUID refundId,
        UUID accountId,
        UUID sourceJournalId,
        UUID accountJournalId,
        BigDecimal sourceAmount,
        BigDecimal accountAmount,
        String currency,
        String differenceCode,
        String tenantId,
        String terminalId,
        Long localSequence,
        UUID messageId) {
}
