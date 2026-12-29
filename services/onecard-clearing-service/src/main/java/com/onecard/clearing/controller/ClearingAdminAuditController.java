package com.onecard.clearing.controller;

import com.onecard.clearing.service.ClearingMerchantService;
import com.onecard.clearing.vo.ClearingAdminAuditPageVO;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@Tag(name = "清算管理审计", description = "查询商户映射、餐券应结批次、付款凭证和差异双人复核记录。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/clearing/v1/admin/audit-records")
@ConditionalOnProperty(name = "onecard.clearing.api.enabled", havingValue = "true")
public class ClearingAdminAuditController {
    private final ClearingMerchantService merchants;

    public ClearingAdminAuditController(ClearingMerchantService merchants) {
        this.merchants = merchants;
    }

    @GetMapping
    @Operation(summary = "查询清算审计记录")
    public Result<ClearingAdminAuditPageVO> list(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(merchants.audit(page, size));
    }
}
