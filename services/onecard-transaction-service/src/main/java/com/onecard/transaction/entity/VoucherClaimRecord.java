package com.onecard.transaction.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record VoucherClaimRecord(
        UUID claimId,
        String campaignId,
        UUID accountId,
        String campaignName,
        String type,
        BigDecimal value,
        BigDecimal threshold,
        String scene,
        BigDecimal remainingAmount,
        int remainingUses,
        String claimStatus,
        String campaignStatus,
        java.time.LocalDate expiresOn,
        Instant claimedAt) {
}
