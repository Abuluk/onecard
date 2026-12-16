package com.onecard.transaction.api.dto;

import java.time.Instant;
import java.util.List;

public record TransactionReconciliationSnapshotPageVO(
        List<TransactionReconciliationSnapshotVO> items,
        Instant nextCreatedAt,
        String nextOperationId,
        TransactionReconciliationType nextRecordType,
        boolean hasMore,
        Instant snapshotAt,
        Instant completeThrough,
        boolean complete) {

    public TransactionReconciliationSnapshotPageVO {
        items = List.copyOf(items);
    }
}
