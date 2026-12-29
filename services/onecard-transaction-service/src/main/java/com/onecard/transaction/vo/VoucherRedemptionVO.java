package com.onecard.transaction.vo;

import java.time.Instant;
import java.util.UUID;

public record VoucherRedemptionVO(
        UUID redemptionId,
        String operationId,
        UUID claimId,
        String campaignId,
        String campaignName,
        UUID accountId,
        String tenantId,
        String terminalId,
        String purchaseAmount,
        String voucherAmount,
        String accountAmount,
        String currency,
        String status,
        Instant redeemedAt) {
}
