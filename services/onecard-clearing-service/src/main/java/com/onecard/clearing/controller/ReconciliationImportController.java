package com.onecard.clearing.controller;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import com.onecard.clearing.api.dto.ReconciliationImportVO;
import com.onecard.clearing.entity.ReconciliationImport;
import com.onecard.clearing.service.ReconciliationImportService;
import com.onecard.common.result.Result;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clearing/internal/v1/reconciliation/imports")
@ConditionalOnProperty(name = "onecard.clearing.api.enabled", havingValue = "true")
public class ReconciliationImportController {
    private final ReconciliationImportService imports;

    public ReconciliationImportController(ReconciliationImportService imports) { this.imports = imports; }

    @PostMapping
    public Result<ReconciliationImportVO> register(@Valid @RequestBody ReconciliationImportDTO request) {
        return Result.success(toResponse(imports.register(request)));
    }

    private static ReconciliationImportVO toResponse(ReconciliationImport value) {
        return new ReconciliationImportVO(value.importId(), value.channelId(), value.batchId(), value.objectRef(),
                value.objectSha256(), value.rowCount(), value.status(), value.createdAt());
    }
}
