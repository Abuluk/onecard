package com.onecard.transaction.controller;

import com.onecard.common.result.Result;
import com.onecard.transaction.api.dto.TransactionReconciliationQuery;
import com.onecard.transaction.api.dto.TransactionReconciliationSnapshotPageVO;
import com.onecard.transaction.service.TransactionReconciliationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "交易对账查询",
        description = "供清结算服务读取交易服务只读快照，不执行资金或交易状态变更。查询条件和分页游标用于按来源时间窗口读取数据。")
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
            description = "用途：向清结算流程提供扣款、充值和终端补传的只读来源数据。使用：按服务记录时间范围和分页游标查询，后续页沿用响应中的游标。该接口不修改交易状态，需要 onecard.transaction.reconciliation.read scope 和允许的服务身份。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<TransactionReconciliationSnapshotPageVO> findSnapshots(
            @Valid @ParameterObject @ModelAttribute TransactionReconciliationQuery query) {
        return Result.success(reconciliationService.findSnapshots(query));
    }
}
