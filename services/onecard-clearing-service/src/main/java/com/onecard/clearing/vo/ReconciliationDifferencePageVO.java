package com.onecard.clearing.vo;

import java.util.List;
import java.util.UUID;

public record ReconciliationDifferencePageVO(
        List<ReconciliationDifferenceVO> items,
        UUID nextDifferenceId,
        String nextRecordType,
        boolean hasMore) {

    public ReconciliationDifferencePageVO {
        items = List.copyOf(items);
    }
}
