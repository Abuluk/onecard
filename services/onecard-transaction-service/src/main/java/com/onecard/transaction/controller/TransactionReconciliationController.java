package com.onecard.transaction.controller;

import com.onecard.common.result.Result;
import com.onecard.transaction.api.dto.TransactionReconciliationQuery;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotPageVO;
import com.onecard.transaction.service.TransactionReconciliationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/transactions/internal/v1/reconciliation")
@ConditionalOnProperty(name = "onecard.transaction.api.enabled", havingValue = "true")
@Validated
public class TransactionReconciliationController {
    private final TransactionReconciliationService reconciliationService;

    public TransactionReconciliationController(TransactionReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    @GetMapping("/snapshots")
    @Operation(summary = "查询交易对账快照",
            description = "按交易服务记录时间分页读取扣款、充值和终端补传记录。需要 onecard.transaction.reconciliation.read scope 和允许的服务身份。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<TransactionReconciliationSnapshotPageVO> findSnapshots(
            @Valid @ParameterObject @ModelAttribute TransactionReconciliationQuery query) {
        return Result.success(reconciliationService.findSnapshots(query));
    }
}
