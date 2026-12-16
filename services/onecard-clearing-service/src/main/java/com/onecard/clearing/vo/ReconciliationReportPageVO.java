package com.onecard.clearing.vo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ReconciliationReportPageVO(List<ReconciliationReportBatchVO> items, Instant registeredAtCutoff,
        Instant nextCreatedAt, UUID nextImportId, boolean hasMore) {
    public ReconciliationReportPageVO {
        items = List.copyOf(items);
    }
}
