package com.onecard.payment.controller;

import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentCreditConfirmationDTO;
import com.onecard.payment.api.dto.PaymentCreditResultVO;
import com.onecard.payment.entity.PaymentCredit;
import com.onecard.payment.service.PaymentCreditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "支付确认入账",
        description = "支付适配服务内部的充值入账接口。只有渠道支付已确认成功后才应提交确认，使用稳定 operationId 以支持重复投递和超时恢复。")
@Validated
@RequestMapping("/api/payment-adapter/internal/v1/credits")
@ConditionalOnProperty(name = "onecard.payment.api.enabled", havingValue = "true")
public class PaymentCreditController {
    private final PaymentCreditService credits;

    public PaymentCreditController(PaymentCreditService credits) {
        this.credits = credits;
    }

    @PostMapping("/confirmed")
    @Operation(
            summary = "确认支付并登记账户入账",
            description = "用途：将已验证成功的渠道支付结果转换为账户充值入账请求。使用：提交 PaymentCreditConfirmationDTO，operationId 沿用支付业务的稳定标识。该接口用于支付确认后的服务端流程，不能用客户端支付页面结果代替渠道确认。")
    public Result<PaymentCreditResultVO> confirm(@Valid @RequestBody PaymentCreditConfirmationDTO request) {
        return Result.success(toResponse(credits.submit(request)));
    }

    @GetMapping("/{operationId}")
    @Operation(
            summary = "查询支付入账状态",
            description = "用途：查询支付确认后账户入账的处理状态和账本分录。使用：传入提交确认时的 operationId，适用于请求超时、消息重复或恢复任务核对。")
    public Result<PaymentCreditResultVO> get(@PathVariable @NotBlank @Size(max = 128) String operationId) {
        return Result.success(toResponse(credits.get(operationId)));
    }

    private static PaymentCreditResultVO toResponse(PaymentCredit value) {
        return new PaymentCreditResultVO(value.operationId(), value.state().name(), value.accountJournalId(),
                value.transactionState());
    }
}
