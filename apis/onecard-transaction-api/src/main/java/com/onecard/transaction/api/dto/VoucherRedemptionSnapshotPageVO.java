package com.onecard.transaction.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record VoucherRedemptionSnapshotPageVO(
        List<VoucherRedemptionSnapshotVO> items,
        Instant snapshotAt,
        Instant completeThrough,
        boolean complete,
        Instant nextRedeemedAt,
        UUID nextRedemptionId,
        boolean hasMore) {
    public VoucherRedemptionSnapshotPageVO {
        items = List.copyOf(items);
    }
}
