package com.onecard.transaction.vo;

import java.time.Instant;
import java.util.UUID;

public record VoucherClaimVO(
        UUID claimId,
        String campaignId,
        String campaignName,
        String type,
        String faceValue,
        String scene,
        String remainingAmount,
        int remainingUses,
        String expires,
        String status,
        Instant claimedAt) {
}
