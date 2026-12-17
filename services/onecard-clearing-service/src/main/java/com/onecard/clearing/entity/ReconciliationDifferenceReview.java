package com.onecard.clearing.entity;

import com.onecard.clearing.dto.ReconciliationDifferenceApprovalDTO;
import com.onecard.clearing.dto.ReconciliationDifferenceReviewDTO;
import java.time.Instant;
import java.util.UUID;

public record ReconciliationDifferenceReview(
        UUID reviewId,
        UUID importId,
        UUID differenceId,
        String recordType,
        int reviewRound,
        ReconciliationDifferenceReviewDTO.Disposition disposition,
        Status status,
        String reviewerSubject,
        String reviewerComment,
        String approverSubject,
        String approverComment,
        Instant createdAt,
        Instant updatedAt) {
    public enum Status {
        PENDING_APPROVAL,
        APPROVED,
        DECLINED
    }
}
