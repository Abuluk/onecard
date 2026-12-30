package com.onecard.account.controller;

import com.onecard.account.api.dto.ClosureRefundLimitVO;
import com.onecard.account.api.dto.ClosureRefundPreparationVO;
import com.onecard.account.api.dto.PrepareClosureRefundDTO;
import com.onecard.account.service.AccountClosureRefundService;
import com.onecard.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@SecurityRequirement(name = "serviceBearer")
@RequestMapping("/api/account/internal/v1/accounts/{accountId}")
public class AccountClosureRefundController {
    private final AccountClosureRefundService service;

    public AccountClosureRefundController(AccountClosureRefundService service) {
        this.service = service;
    }

    @GetMapping("/closure-refunds/{paymentId}/limit")
    @Operation(summary = "查询销户退款的原充值剩余金额", description = "要求支付服务身份和 onecard.account.funds.reverse scope。")
    public Result<ClosureRefundLimitVO> limit(@PathVariable UUID accountId, @PathVariable UUID paymentId) {
        return Result.success(service.limit(accountId, paymentId));
    }

    @PostMapping("/closure-refund-holds")
    @Operation(summary = "核对并锁定销户退款资金", description = "重试复用 reversalOperationId。渠道退款完成后使用该编号冲正入账。")
    public Result<ClosureRefundPreparationVO> prepare(@PathVariable UUID accountId, @Valid @RequestBody PrepareClosureRefundDTO request) {
        return Result.success(service.prepare(accountId, request));
    }

    @DeleteMapping("/closure-refund-holds/{reversalOperationId}")
    @Operation(summary = "释放未退款的销户资金锁定", description = "仅在支付渠道确认未退款后调用，重复调用结果一致。")
    public Result<Void> release(@PathVariable UUID accountId, @PathVariable @Size(max = 128) String reversalOperationId) {
        service.release(accountId, reversalOperationId);
        return Result.success(null);
    }
}
