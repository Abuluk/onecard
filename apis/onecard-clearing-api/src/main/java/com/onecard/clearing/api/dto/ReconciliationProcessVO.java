package com.onecard.clearing.api.dto;

import java.util.List;
import java.util.UUID;

public record ReconciliationProcessVO(
        UUID importId,
        String channelId,
        String batchId,
        String ruleVersion,
        String status,
        int sourceRowCount,
        int matchedCount,
        int differenceCount,
        boolean emptyTemplate,
        List<ReconciliationDifferenceVO> differences) {
}
