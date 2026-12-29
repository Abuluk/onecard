package com.onecard.transaction.api.dto;

import java.time.Instant;
import java.util.UUID;

public record VoucherRedemptionSnapshotVO(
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
        Instant occurredAt,
        Instant redeemedAt) {
}
