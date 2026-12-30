package com.onecard.payment.controller;

import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentPlatformStatus;
import com.onecard.payment.dto.AdminRechargeOrderQuery;
import com.onecard.payment.service.PaymentRecordsService;
import com.onecard.payment.vo.AdminRechargeOrderVO;
import com.onecard.payment.vo.OwnRechargeRefundVO;
import com.onecard.payment.vo.PaymentRecordPageVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "充值与退款记录")
@SecurityRequirement(name = "bearerAuth")
public class PaymentRecordsController {
    private final PaymentRecordsService records;

    public PaymentRecordsController(PaymentRecordsService records) {
        this.records = records;
    }

    @GetMapping("/api/payments/v1/admin/recharge-orders")
    @Operation(summary = "分页查询充值订单", description = "管理员可按账户 UUID 和支付状态筛选，包含未支付及已关闭订单。")
    public Result<PaymentRecordPageVO<AdminRechargeOrderVO>> orders(
            @RequestParam(required = false) UUID accountId,
            @RequestParam(required = false) PaymentPlatformStatus status,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return Result.success(records.orders(new AdminRechargeOrderQuery(accountId, status, page, size)));
    }

    @GetMapping("/api/payments/v1/me/recharge-orders/refunds")
    @Operation(summary = "分页查询我的充值退款", description = "通过 Access Token 的 sub 限定所有权，返回退款及账务状态。")
    public Result<PaymentRecordPageVO<OwnRechargeRefundVO>> refunds(
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            JwtAuthenticationToken authentication) {
        UUID accountId;
        try {
            accountId = UUID.fromString(authentication.getToken().getSubject());
        } catch (IllegalArgumentException invalidSubject) {
            throw new BizException("INVALID_ACCOUNT_SUBJECT", "Authenticated subject is not a valid account identifier");
        }
        return Result.success(records.refunds(accountId, page, size));
    }
}
