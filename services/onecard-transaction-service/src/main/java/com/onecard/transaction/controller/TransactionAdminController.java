package com.onecard.transaction.controller;

import com.onecard.common.result.Result;
import com.onecard.transaction.dto.AdminTransactionReversalDTO;
import com.onecard.transaction.dto.TransactionAdminQuery;
import com.onecard.transaction.service.TransactionAdminService;
import com.onecard.transaction.vo.AdminTransactionPageVO;
import com.onecard.transaction.vo.AdminTransactionReversalVO;
import com.onecard.transaction.vo.TransactionAdminSummaryVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@ConditionalOnProperty(name = "onecard.transaction.api.enabled", havingValue = "true")
@Tag(name = "管理员交易工作台", description = "管理员查询已完成消费流水和发起账户账务冲正。")
@SecurityRequirement(name = "bearerAuth")
@RequestMapping("/api/transactions/v1/admin")
public class TransactionAdminController {
    private final TransactionAdminService service;

    public TransactionAdminController(TransactionAdminService service) {
        this.service = service;
    }

    @GetMapping("/transactions")
    @Operation(summary = "分页查询已完成消费", description = "仅显示已完成交易，冲正金额和累计上限由账户账务服务校验。")
    public Result<AdminTransactionPageVO> list(@Valid @ParameterObject @ModelAttribute TransactionAdminQuery query) {
        return Result.success(service.list(query));
    }

    @GetMapping("/summary")
    @Operation(summary = "查询今日消费汇总", description = "按 UTC 日期统计已完成消费笔数和金额。")
    public Result<TransactionAdminSummaryVO> summary() {
        return Result.success(service.summary());
    }

    @PostMapping("/transactions/{operationId}/reversals")
    @Operation(summary = "冲正消费交易", description = "发起账户账务反向操作，支持部分冲正。operationId 在同一请求重试时保持不变，账户服务会校验原交易、累计金额和可用账务状态。")
    public Result<AdminTransactionReversalVO> reverse(
            @PathVariable @Size(max = 128) String operationId,
            @Valid @RequestBody AdminTransactionReversalDTO request,
            JwtAuthenticationToken authentication) {
        return Result.success(service.reverse(operationId, request, authentication.getToken().getSubject()));
    }
}
