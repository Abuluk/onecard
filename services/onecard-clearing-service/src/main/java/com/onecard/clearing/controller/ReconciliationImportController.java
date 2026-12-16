package com.onecard.clearing.controller;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.api.dto.ReconciliationImportVO;
import com.onecard.clearing.api.dto.ReconciliationProcessVO;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.service.AlipayTradeBillReconciliationService;
import com.onecard.clearing.service.ReconciliationImportService;
import com.onecard.common.result.Result;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/clearing/internal/v1/reconciliation/imports")
@ConditionalOnProperty(name = "onecard.clearing.api.enabled", havingValue = "true")
public class ReconciliationImportController {
    private final ReconciliationImportService imports;
    private final AlipayTradeBillReconciliationService tradeBills;

    public ReconciliationImportController(ReconciliationImportService imports,
            AlipayTradeBillReconciliationService tradeBills) {
        this.imports = imports;
        this.tradeBills = tradeBills;
    }

    @PostMapping
    @Operation(summary = "注册支付宝账单导入",
            description = "固定账单来源时间范围、文件摘要和批次身份。需要 onecard.clearing.reconciliation.import scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationImportVO> register(@Valid @RequestBody ReconciliationImportDTO request) {
        return Result.success(toResponse(imports.register(request)));
    }

    @PostMapping(path = "/{importId}/alipay-trade-bill", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "处理支付宝账单",
            description = "使用注册时封存的来源时间范围处理账单。需要 onecard.clearing.reconciliation.import scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationProcessVO> processAlipayTradeBill(@PathVariable UUID importId,
            @RequestPart("file") MultipartFile file) {
        return Result.success(tradeBills.process(importId, file));
    }

    private static ReconciliationImportVO toResponse(ReconciliationImport value) {
        return new ReconciliationImportVO(value.importId(), value.channelId(), value.batchId(), value.objectRef(),
                value.objectSha256(), value.rowCount(), value.ruleVersion(), value.status(), value.from(),
                value.to(), value.createdAt());
    }
}
