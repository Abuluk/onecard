package com.onecard.clearing.controller;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.dto.ReconciliationDifferenceQuery;
import com.onecard.clearing.dto.ReconciliationImportRequestDTO;
import com.onecard.clearing.dto.ReconciliationDifferenceApprovalDTO;
import com.onecard.clearing.dto.ReconciliationDifferenceReviewDTO;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.entity.ReconciliationDifferenceReview;
import com.onecard.clearing.service.AlipayTradeBillReconciliationService;
import com.onecard.clearing.service.ReconciliationImportService;
import com.onecard.clearing.service.ReconciliationDifferenceQueryService;
import com.onecard.clearing.service.ReconciliationDifferenceReviewService;
import com.onecard.common.result.Result;
import com.onecard.clearing.vo.ReconciliationDifferenceVO;
import com.onecard.clearing.vo.ReconciliationDifferencePageVO;
import com.onecard.clearing.vo.ReconciliationDifferenceReviewVO;
import com.onecard.clearing.vo.ReconciliationImportResultVO;
import com.onecard.clearing.vo.ReconciliationProcessVO;
import com.onecard.clearing.mapper.ReconciliationDifferenceQueryMapper.DifferenceRow;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.GetMapping;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@Tag(
        name = "账单导入与差异复核",
        description = "清结算操作接口。流程为登记固定账单批次、上传并处理账单、查询差异、提交复核建议，再由不同人员审批。差异审批仅记录处置，不直接修改账户资金。")
@RequestMapping("/api/clearing/internal/v1/reconciliation/imports")
@ConditionalOnProperty(name = "onecard.clearing.api.enabled", havingValue = "true")
public class ReconciliationImportController {
    private final ReconciliationImportService imports;
    private final AlipayTradeBillReconciliationService tradeBills;
    private final ReconciliationDifferenceQueryService differences;
    private final ReconciliationDifferenceReviewService reviews;

    public ReconciliationImportController(ReconciliationImportService imports,
            AlipayTradeBillReconciliationService tradeBills,
            ReconciliationDifferenceQueryService differences, ReconciliationDifferenceReviewService reviews) {
        this.imports = imports;
        this.tradeBills = tradeBills;
        this.differences = differences;
        this.reviews = reviews;
    }

    @PostMapping
    @Operation(summary = "注册支付宝账单导入",
            description = "用途：创建可审计的渠道账单导入批次。使用：提交 ReconciliationImportRequestDTO 中的渠道、批次、账单对象引用、SHA-256 摘要、行数和业务日。注册会固定来源范围，之后通过账单处理接口上传匹配文件。需要 onecard.clearing.reconciliation.import scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationImportResultVO> register(@Valid @RequestBody ReconciliationImportRequestDTO request) {
        ReconciliationImportDTO contract = new ReconciliationImportDTO(request.channelId(), request.batchId(),
                request.objectRef(), request.objectSha256(), request.rowCount(), request.businessDay(),
                request.recheckOfImportId(), request.recheckReason());
        return Result.success(toResponse(imports.register(contract)));
    }

    @PostMapping(path = "/{importId}/alipay-trade-bill", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "处理支付宝账单",
            description = "用途：解析已登记批次的支付宝交易账单，并与交易及账户来源快照匹配。使用：以 multipart/form-data 上传名为 file 的账单文件，importId 必须来自注册步骤。重复上传按批次和文件身份处理。需要 onecard.clearing.reconciliation.import scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationProcessVO> processAlipayTradeBill(@PathVariable UUID importId,
            @RequestPart("file") MultipartFile file) {
        return Result.success(tradeBills.process(importId, file));
    }

    @GetMapping("/{importId}/differences")
    @Operation(summary = "分页查询账单和来源差异",
            description = "用途：查看账单与平台来源数据之间缺失、重复或金额不一致的差异。使用：传入 importId 和分页查询条件，后续页使用响应中的差异游标。需要 onecard.clearing.reconciliation.read scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationDifferencePageVO> differences(@PathVariable UUID importId,
            @Valid @ModelAttribute @ParameterObject ReconciliationDifferenceQuery query) {
        var page = differences.page(importId, query.afterDifferenceId(), query.afterRecordType(), query.limit());
        return Result.success(new ReconciliationDifferencePageVO(page.items().stream()
                .map(ReconciliationImportController::toDifference).toList(), page.nextDifferenceId(),
                page.nextRecordType(), page.hasMore()));
    }

    @PostMapping("/{importId}/differences/{differenceId}/review")
    @Operation(summary = "提交差异处置建议",
            description = "用途：由复核人对单条差异提交 ACCEPT_DIFFERENCE 或 FOLLOW_UP 建议和审计备注。使用：传 importId、differenceId、recordType 与 ReconciliationDifferenceReviewDTO。建议阶段只记录意见，不发起资金操作。"
                    + "需要 reviewer allowlist 客户端和 onecard.clearing.reconciliation.review scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationDifferenceReviewVO> review(@PathVariable UUID importId,
            @PathVariable UUID differenceId, @RequestParam String recordType,
            @Valid @RequestBody ReconciliationDifferenceReviewDTO request, @AuthenticationPrincipal Jwt jwt) {
        return Result.success(toReviewResponse(reviews.recommend(importId, differenceId, recordType, request,
                jwt.getSubject())));
    }

    @PostMapping("/{importId}/differences/{differenceId}/approval")
    @Operation(summary = "批准或拒绝差异处置建议",
            description = "用途：由审批人批准或拒绝已提交的差异处置建议。使用：传 importId、differenceId、recordType 和 ReconciliationDifferenceApprovalDTO。审批人与建议人必须是不同 JWT subject，审批只记录处置结果，不发起账户资金操作。"
                    + "需要独立 approver allowlist 客户端和 onecard.clearing.reconciliation.approve scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationDifferenceReviewVO> approve(@PathVariable UUID importId,
            @PathVariable UUID differenceId, @RequestParam String recordType,
            @Valid @RequestBody ReconciliationDifferenceApprovalDTO request, @AuthenticationPrincipal Jwt jwt) {
        return Result.success(toReviewResponse(reviews.decide(importId, differenceId, recordType, request,
                jwt.getSubject())));
    }

    @GetMapping("/{importId}/differences/{differenceId}/review")
    @Operation(summary = "查询差异复核状态",
            description = "用途：查询该差异的建议、审批决定、处理人和审计备注。使用：传入 importId、differenceId 和 recordType。需要 onecard.clearing.reconciliation.read scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationDifferenceReviewVO> review(@PathVariable UUID importId,
            @PathVariable UUID differenceId, @RequestParam String recordType) {
        return Result.success(toReviewResponse(reviews.find(importId, differenceId, recordType)));
    }

    private static ReconciliationImportResultVO toResponse(ReconciliationImport value) {
        return new ReconciliationImportResultVO(value.importId(), value.channelId(), value.batchId(), value.objectRef(),
                value.objectSha256(), value.rowCount(), value.ruleVersion(), value.status(), value.businessDay(),
                value.from(), value.to(), value.recheckOfImportId(), value.recheckReason(), value.importRevision(),
                value.createdAt());
    }

    private static ReconciliationDifferenceVO toDifference(
            DifferenceRow difference) {
        return new ReconciliationDifferenceVO(difference.differenceId(),
                difference.recordType(), difference.operationId(), difference.sourceRowNumber(),
                difference.businessType(), difference.merchantOrderNo(), difference.providerTradeNo(),
                difference.refundRequestNo(), difference.providerAmount(), difference.serviceFee(),
                difference.paymentId(), difference.refundId(), difference.accountId(), difference.sourceJournalId(),
                difference.accountJournalId(), difference.sourceAmount(), difference.accountAmount(),
                difference.currency(), difference.differenceCode(), difference.tenantId(), difference.terminalId(),
                difference.localSequence(), difference.messageId());
    }

    private static ReconciliationDifferenceReviewVO toReviewResponse(ReconciliationDifferenceReview value) {
        return value == null ? null : new ReconciliationDifferenceReviewVO(value.reviewId(), value.importId(),
                value.differenceId(), value.recordType(), value.reviewRound(), value.disposition(), value.status(),
                value.reviewerSubject(), value.reviewerComment(), value.approverSubject(), value.approverComment(),
                value.createdAt(), value.updatedAt());
    }
}
