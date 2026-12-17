package com.onecard.clearing.vo;

import com.onecard.clearing.dto.ReconciliationDifferenceReviewDTO;
import com.onecard.clearing.entity.ReconciliationDifferenceReview;
import java.time.Instant;
import java.util.UUID;

public record ReconciliationDifferenceReviewVO(
        UUID reviewId,
        UUID importId,
        UUID differenceId,
        String recordType,
        int reviewRound,
        ReconciliationDifferenceReviewDTO.Disposition disposition,
        ReconciliationDifferenceReview.Status status,
        String reviewerSubject,
        String reviewerComment,
        String approverSubject,
        String approverComment,
        Instant createdAt,
        Instant updatedAt) {
}
