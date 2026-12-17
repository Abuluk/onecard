package com.onecard.clearing.vo;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record ReconciliationReportBatchVO(UUID importId, String channelId, String batchId, String status,
        Instant registeredAt, LocalDate businessDay, Instant sourceRangeFrom, Instant sourceRangeTo, int sourceRowCount,
        int matchedCount, int billDifferenceCount, long sourceDifferenceCount,
        List<ReconciliationDifferenceCategoryVO> differenceCategories) {
    public ReconciliationReportBatchVO {
        differenceCategories = List.copyOf(differenceCategories);
    }
}
