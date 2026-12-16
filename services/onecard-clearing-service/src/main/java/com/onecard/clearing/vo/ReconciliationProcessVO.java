package com.onecard.clearing.vo;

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
        int sourceDifferenceCount,
        boolean emptyTemplate,
        List<ReconciliationDifferenceVO> differences,
        List<ReconciliationDifferenceVO> sourceDifferences) {

    public ReconciliationProcessVO {
        differences = List.copyOf(differences);
        sourceDifferences = List.copyOf(sourceDifferences);
    }
}
