package com.onecard.clearing.controller;

import com.onecard.clearing.dto.ReconciliationDifferenceApprovalDTO;
import com.onecard.clearing.dto.ReconciliationDifferenceQuery;
import com.onecard.clearing.dto.ReconciliationDifferenceReviewDTO;
import com.onecard.clearing.entity.ReconciliationDifferenceReview;
import com.onecard.clearing.mapper.ReconciliationDifferenceQueryMapper.DifferenceRow;
import com.onecard.clearing.service.ReconciliationDifferenceQueryService;
import com.onecard.clearing.service.ReconciliationDifferenceReviewService;
import com.onecard.clearing.vo.ReconciliationDifferencePageVO;
import com.onecard.clearing.vo.ReconciliationDifferenceReviewVO;
import com.onecard.clearing.vo.ReconciliationDifferenceVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "清算差异复核", description = "管理员查看渠道账单与平台来源差异，复核建议与审批分开留痕。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/clearing/v1/admin/reconciliation-batches/{importId}/differences")
@ConditionalOnProperty(name = "onecard.clearing.api.enabled", havingValue = "true")
public class AdminReconciliationDifferenceController {
    private final ReconciliationDifferenceQueryService differences;
    private final ReconciliationDifferenceReviewService reviews;

    public AdminReconciliationDifferenceController(ReconciliationDifferenceQueryService differences,
            ReconciliationDifferenceReviewService reviews) {
        this.differences = differences;
        this.reviews = reviews;
    }

    @GetMapping
    @Operation(summary = "分页查询对账差异")
    public Result<ReconciliationDifferencePageVO> list(@PathVariable UUID importId,
            @Valid @ModelAttribute @ParameterObject ReconciliationDifferenceQuery query) {
        var page = differences.page(importId, query.afterDifferenceId(), query.afterRecordType(), query.limit());
        return Result.success(new ReconciliationDifferencePageVO(page.items().stream()
                .map(AdminReconciliationDifferenceController::toDifference).toList(), page.nextDifferenceId(),
                page.nextRecordType(), page.hasMore()));
    }

    @GetMapping("/{differenceId}/review")
    @Operation(summary = "查询差异复核状态")
    public Result<ReconciliationDifferenceReviewVO> reviewState(@PathVariable UUID importId,
            @PathVariable UUID differenceId, @RequestParam String recordType) {
        return Result.success(toReview(reviews.findOptional(importId, differenceId, recordType)));
    }

    @PostMapping("/{differenceId}/review")
    @Operation(summary = "提交差异处置建议", description = "由审计员提出处置建议。后续审批由另一名管理员完成，处置过程不直接修改资金。")
    public Result<ReconciliationDifferenceReviewVO> review(@PathVariable UUID importId,
            @PathVariable UUID differenceId, @RequestParam String recordType,
            @Valid @RequestBody ReconciliationDifferenceReviewDTO request,
            JwtAuthenticationToken authentication) {
        return Result.success(toReview(reviews.recommend(importId, differenceId, recordType, request,
                actor(authentication))));
    }

    @PostMapping("/{differenceId}/approval")
    @Operation(summary = "批准或拒绝差异处置", description = "审批人与复核建议人必须是不同的登录账户。")
    public Result<ReconciliationDifferenceReviewVO> approve(@PathVariable UUID importId,
            @PathVariable UUID differenceId, @RequestParam String recordType,
            @Valid @RequestBody ReconciliationDifferenceApprovalDTO request,
            JwtAuthenticationToken authentication) {
        return Result.success(toReview(reviews.decide(importId, differenceId, recordType, request,
                actor(authentication))));
    }

    private static String actor(JwtAuthenticationToken authentication) {
        String subject = authentication.getToken().getSubject();
        if (subject == null || subject.isBlank()) {
            throw new BizException("ACCESS_DENIED", "Authenticated administrator subject is missing");
        }
        return subject;
    }

    private static ReconciliationDifferenceVO toDifference(DifferenceRow value) {
        return new ReconciliationDifferenceVO(value.differenceId(), value.recordType(), value.operationId(),
                value.sourceRowNumber(), value.businessType(), value.merchantOrderNo(), value.providerTradeNo(),
                value.refundRequestNo(), value.providerAmount(), value.serviceFee(), value.paymentId(), value.refundId(),
                value.accountId(), value.sourceJournalId(), value.accountJournalId(), value.sourceAmount(),
                value.accountAmount(), value.currency(), value.differenceCode(), value.tenantId(), value.terminalId(),
                value.localSequence(), value.messageId());
    }

    private static ReconciliationDifferenceReviewVO toReview(ReconciliationDifferenceReview value) {
        return value == null ? null : new ReconciliationDifferenceReviewVO(value.reviewId(), value.importId(),
                value.differenceId(), value.recordType(), value.reviewRound(), value.disposition(), value.status(),
                value.reviewerSubject(), value.reviewerComment(), value.approverSubject(), value.approverComment(),
                value.createdAt(), value.updatedAt());
    }
}
