package com.onecard.clearing.controller;

import com.onecard.clearing.dto.ReconciliationReportQuery;
import com.onecard.clearing.service.ReconciliationReportService;
import com.onecard.clearing.vo.ReconciliationReportPageVO;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "运营清结算报表", description = "管理员查询已导入并处理的对账批次及差异统计。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/clearing/v1/admin/reconciliation-batches")
@ConditionalOnProperty(name = "onecard.clearing.api.enabled", havingValue = "true")
public class AdminReconciliationReportController {
    private final ReconciliationReportService reports;

    public AdminReconciliationReportController(ReconciliationReportService reports) {
        this.reports = reports;
    }

    @GetMapping
    @Operation(summary = "查询结算对账批次", description = "返回清算服务已持久化的账单对账批次。分页使用稳定游标，后续页须原样传回 registeredAtCutoff、afterCreatedAt 和 afterImportId。")
    public Result<ReconciliationReportPageVO> list(
            @Valid @ParameterObject @ModelAttribute ReconciliationReportQuery query) {
        var page = reports.page(query);
        return Result.success(new ReconciliationReportPageVO(page.items(), page.registeredAtCutoff(),
                page.nextCreatedAt(), page.nextImportId(), page.hasMore()));
    }

}
