package com.onecard.clearing.controller;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.dto.ReconciliationDifferenceQuery;
import com.onecard.clearing.dto.ReconciliationImportRequestDTO;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.service.AlipayTradeBillReconciliationService;
import com.onecard.clearing.service.ReconciliationImportService;
import com.onecard.clearing.service.ReconciliationDifferenceQueryService;
import com.onecard.common.result.Result;
import com.onecard.clearing.vo.ReconciliationDifferenceVO;
import com.onecard.clearing.vo.ReconciliationDifferencePageVO;
import com.onecard.clearing.vo.ReconciliationImportResultVO;
import com.onecard.clearing.vo.ReconciliationProcessVO;
import com.onecard.clearing.mapper.ReconciliationDifferenceQueryMapper.DifferenceRow;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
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
@RequestMapping("/api/clearing/internal/v1/reconciliation/imports")
@ConditionalOnProperty(name = "onecard.clearing.api.enabled", havingValue = "true")
public class ReconciliationImportController {
    private final ReconciliationImportService imports;
    private final AlipayTradeBillReconciliationService tradeBills;
    private final ReconciliationDifferenceQueryService differences;

    public ReconciliationImportController(ReconciliationImportService imports,
            AlipayTradeBillReconciliationService tradeBills,
            ReconciliationDifferenceQueryService differences) {
        this.imports = imports;
        this.tradeBills = tradeBills;
        this.differences = differences;
    }

    @PostMapping
    @Operation(summary = "注册支付宝账单导入",
            description = "固定账单来源时间范围、文件摘要和批次身份。需要 onecard.clearing.reconciliation.import scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationImportResultVO> register(@Valid @RequestBody ReconciliationImportRequestDTO request) {
        ReconciliationImportDTO contract = new ReconciliationImportDTO(request.channelId(), request.batchId(),
                request.objectRef(), request.objectSha256(), request.rowCount(), request.from(), request.to());
        return Result.success(toResponse(imports.register(contract)));
    }

    @PostMapping(path = "/{importId}/alipay-trade-bill", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "处理支付宝账单",
            description = "使用注册时封存的来源时间范围处理账单。需要 onecard.clearing.reconciliation.import scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationProcessVO> processAlipayTradeBill(@PathVariable UUID importId,
            @RequestPart("file") MultipartFile file) {
        return Result.success(tradeBills.process(importId, file));
    }

    @GetMapping("/{importId}/differences")
    @Operation(summary = "分页查询账单和来源差异",
            description = "按差异稳定身份续页。需要 onecard.clearing.reconciliation.read scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationDifferencePageVO> differences(@PathVariable UUID importId,
            @Valid @ModelAttribute @ParameterObject ReconciliationDifferenceQuery query) {
        var page = differences.page(importId, query.afterDifferenceId(), query.afterRecordType(), query.limit());
        return Result.success(new ReconciliationDifferencePageVO(page.items().stream()
                .map(ReconciliationImportController::toDifference).toList(), page.nextDifferenceId(),
                page.nextRecordType(), page.hasMore()));
    }

    private static ReconciliationImportResultVO toResponse(ReconciliationImport value) {
        return new ReconciliationImportResultVO(value.importId(), value.channelId(), value.batchId(), value.objectRef(),
                value.objectSha256(), value.rowCount(), value.ruleVersion(), value.status(), value.from(),
                value.to(), value.createdAt());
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
}
