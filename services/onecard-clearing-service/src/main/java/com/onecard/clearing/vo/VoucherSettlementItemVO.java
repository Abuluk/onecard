package com.onecard.clearing.vo;

import java.util.UUID;

public record VoucherSettlementItemVO(
        UUID itemId,
        UUID originItemId,
        UUID batchId,
        String merchantId,
        String merchantName,
        String tenantId,
        String terminalId,
        String windowName,
        int redemptionCount,
        String purchaseAmount,
        String voucherAmount,
        String accountAmount,
        String paidAmount,
        String outstandingAmount,
        String status) {
}
