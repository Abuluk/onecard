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
@Tag(
        name = "清结算只读报表",
        description = "供财务及授权查询服务浏览清结算批次和差异汇总，不触发来源导入、复核审批或资金变更。")
@RequestMapping("/api/clearing/internal/v1/reconciliation/reports")
@ConditionalOnProperty(name = "onecard.clearing.api.enabled", havingValue = "true")
public class ReconciliationReportController {
    private final ReconciliationReportService reports;

    public ReconciliationReportController(ReconciliationReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/batches")
    @Operation(summary = "分页查询只读对账批次报表",
            description = "按登记时间半开范围、业务日、渠道、批次状态和差异类型筛选清结算自有数据。"
                    + "第一页返回 registeredAtCutoff，后续页需连同 afterCreatedAt 和 afterImportId 传回。"
                    + "截止值使用 create_time，不代表数据库提交水位。"
                    + "需要 onecard.clearing.reconciliation.read scope。")
    @SecurityRequirement(name = "serviceBearer")
    public Result<ReconciliationReportPageVO> batches(@Valid @ModelAttribute @ParameterObject
            ReconciliationReportQuery query) {
        var page = reports.page(query);
        return Result.success(new ReconciliationReportPageVO(page.items(), page.registeredAtCutoff(), page.nextCreatedAt(),
                page.nextImportId(), page.hasMore()));
    }
}
