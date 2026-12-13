package com.onecard.clearing.controller;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.api.dto.ReconciliationImportVO;
import com.onecard.clearing.api.dto.ReconciliationProcessVO;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.service.AlipayTradeBillReconciliationService;
import com.onecard.clearing.service.ReconciliationImportService;
import com.onecard.common.result.Result;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
    public Result<ReconciliationImportVO> register(@Valid @RequestBody ReconciliationImportDTO request) {
        return Result.success(toResponse(imports.register(request)));
    }

    @PostMapping(path = "/{importId}/alipay-trade-bill", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<ReconciliationProcessVO> processAlipayTradeBill(@PathVariable UUID importId,
            @RequestPart("file") MultipartFile file, @RequestParam Instant from, @RequestParam Instant to) {
        return Result.success(tradeBills.process(importId, file, from, to));
    }

    private static ReconciliationImportVO toResponse(ReconciliationImport value) {
        return new ReconciliationImportVO(value.importId(), value.channelId(), value.batchId(), value.objectRef(),
                value.objectSha256(), value.rowCount(), value.ruleVersion(), value.status(), value.createdAt());
    }
}
