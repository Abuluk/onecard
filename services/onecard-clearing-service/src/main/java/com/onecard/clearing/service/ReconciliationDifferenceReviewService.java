package com.onecard.clearing.service;

import com.onecard.clearing.dto.ReconciliationDifferenceApprovalDTO;
import com.onecard.clearing.dto.ReconciliationDifferenceReviewDTO;
import com.onecard.clearing.entity.ReconciliationDifferenceReview;
import com.onecard.clearing.mapper.ReconciliationDifferenceReviewMapper;
import com.onecard.clearing.mapper.ReconciliationImportMapper;
import com.onecard.common.exception.BizException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
public class ReconciliationDifferenceReviewService {
    private final ReconciliationDifferenceReviewMapper reviews;
    private final ReconciliationImportMapper imports;
    private final Clock clock;

    @Autowired
    public ReconciliationDifferenceReviewService(ReconciliationDifferenceReviewMapper reviews,
            ReconciliationImportMapper imports) {
        this(reviews, imports, Clock.systemUTC());
    }

    ReconciliationDifferenceReviewService(ReconciliationDifferenceReviewMapper reviews,
            ReconciliationImportMapper imports, Clock clock) {
        this.reviews = reviews;
        this.imports = imports;
        this.clock = clock;
    }

    @Transactional
    public ReconciliationDifferenceReview recommend(UUID importId, UUID differenceId, String recordType,
            @Valid ReconciliationDifferenceReviewDTO request, @NotBlank String reviewer) {
        var reconciliation = imports.findByIdForUpdate(importId);
        if (reconciliation == null) {
            throw new BizException("NOT_FOUND", "Reconciliation import was not found");
        }
        if (!"MANUAL_REVIEW".equals(reconciliation.status())) {
            throw new BizException("REVIEW_NOT_READY", "Only manual-review batches can accept difference reviews");
        }
        if (!reviews.differenceExists(importId, differenceId, recordType)) {
            throw new BizException("NOT_FOUND", "Reconciliation difference was not found");
        }
        ReconciliationDifferenceReview latest = reviews.findLatest(importId, differenceId, recordType, true);
        String comment = request.comment().trim();
        if (latest != null && latest.status() == ReconciliationDifferenceReview.Status.PENDING_APPROVAL) {
            if (latest.reviewerSubject().equals(reviewer) && latest.disposition() == request.disposition()
                    && latest.reviewerComment().equals(comment)) return latest;
            throw new BizException("REVIEW_PENDING_APPROVAL", "A difference review is awaiting approval");
        }
        if (latest != null && latest.status() == ReconciliationDifferenceReview.Status.APPROVED) {
            throw new BizException("REVIEW_FINAL", "The difference review is already approved");
        }
        return reviews.insert(UUID.randomUUID(), importId, differenceId, recordType,
                latest == null ? 1 : latest.reviewRound() + 1, request.disposition(), reviewer, comment, now());
    }

    @Transactional
    public ReconciliationDifferenceReview decide(UUID importId, UUID differenceId, String recordType,
            @Valid ReconciliationDifferenceApprovalDTO request, @NotBlank String approver) {
        var reconciliation = imports.findByIdForUpdate(importId);
        if (reconciliation == null) {
            throw new BizException("NOT_FOUND", "Reconciliation import was not found");
        }
        if (!"MANUAL_REVIEW".equals(reconciliation.status())) {
            throw new BizException("REVIEW_NOT_READY", "Only manual-review batches can approve difference reviews");
        }
        ReconciliationDifferenceReview review = reviews.findLatest(importId, differenceId, recordType, true);
        if (review == null) throw new BizException("NOT_FOUND", "Pending difference review was not found");
        if (review.status() != ReconciliationDifferenceReview.Status.PENDING_APPROVAL) {
            ReconciliationDifferenceReview.Status requestedStatus = request.decision()
                    == ReconciliationDifferenceApprovalDTO.Decision.APPROVE
                            ? ReconciliationDifferenceReview.Status.APPROVED
                            : ReconciliationDifferenceReview.Status.DECLINED;
            if (review.status() == requestedStatus && approver.equals(review.approverSubject())
                    && request.comment().trim().equals(review.approverComment())) return review;
            throw new BizException("REVIEW_NOT_PENDING", "The difference review is not awaiting approval");
        }
        if (review.reviewerSubject().equals(approver)) {
            throw new BizException("REVIEW_ACTOR_NOT_SEPARATE",
                    "The reviewer and approver must be different authenticated subjects");
        }
        ReconciliationDifferenceReview.Status status = request.decision()
                == ReconciliationDifferenceApprovalDTO.Decision.APPROVE
                        ? ReconciliationDifferenceReview.Status.APPROVED
                        : ReconciliationDifferenceReview.Status.DECLINED;
        if (!reviews.decide(review.reviewId(), status, approver, request.comment().trim(), now())) {
            throw new BizException("REVIEW_CONFLICT", "The pending difference review changed concurrently");
        }
        return reviews.findLatest(importId, differenceId, recordType, false);
    }

    public ReconciliationDifferenceReview find(UUID importId, UUID differenceId, String recordType) {
        if (!reviews.differenceExists(importId, differenceId, recordType)) {
            throw new BizException("NOT_FOUND", "Reconciliation difference was not found");
        }
        ReconciliationDifferenceReview result = reviews.findLatest(importId, differenceId, recordType, false);
        if (result == null) throw new BizException("NOT_FOUND", "Difference review was not found");
        return result;
    }

    public ReconciliationDifferenceReview findOptional(UUID importId, UUID differenceId, String recordType) {
        if (!reviews.differenceExists(importId, differenceId, recordType)) {
            throw new BizException("NOT_FOUND", "Reconciliation difference was not found");
        }
        return reviews.findLatest(importId, differenceId, recordType, false);
    }

    private java.time.Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
