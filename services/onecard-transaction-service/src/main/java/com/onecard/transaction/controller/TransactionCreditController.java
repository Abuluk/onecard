package com.onecard.transaction.controller;

import com.onecard.common.result.Result;
import com.onecard.transaction.api.dto.TransactionCreditDTO;
import com.onecard.transaction.api.dto.TransactionCreditOutcomeDTO;
import com.onecard.transaction.api.dto.TransactionCreditVO;
import com.onecard.transaction.entity.TransactionCredit;
import com.onecard.transaction.service.TransactionCreditService;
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
        name = "交易入账结果",
        description = "支付适配等上游服务调用的入账跟踪接口。交易服务记录入账流程状态，账户服务仍是账本的唯一写入方。")
@Validated
@RequestMapping("/api/transactions/internal/v1/credits")
@ConditionalOnProperty(name = "onecard.transaction.api.enabled", havingValue = "true")
public class TransactionCreditController {
    private final TransactionCreditService transactions;

    public TransactionCreditController(TransactionCreditService transactions) {
        this.transactions = transactions;
    }

    @PostMapping
    @Operation(
            summary = "登记交易入账请求",
            description = "用途：登记由上游服务确认的入账业务。使用：提交 TransactionCreditDTO，operationId 作为幂等标识。请求登记后按业务流程报告结果，并使用查询接口确认终态。")
    public Result<TransactionCreditVO> submit(@Valid @RequestBody TransactionCreditDTO request) {
        return Result.success(toResponse(transactions.submit(request)));
    }

    @PostMapping("/{operationId}/outcome")
    @Operation(
            summary = "报告入账处理结果",
            description = "用途：把上游入账结果回传交易服务以推进状态。使用：路径 operationId 必须与初始请求一致，正文提交 TransactionCreditOutcomeDTO。")
    public Result<TransactionCreditVO> outcome(@PathVariable @NotBlank @Size(max = 128) String operationId,
            @Valid @RequestBody TransactionCreditOutcomeDTO request) {
        return Result.success(toResponse(transactions.recordOutcome(operationId, request)));
    }

    @GetMapping("/{operationId}")
    @Operation(
            summary = "查询交易入账状态",
            description = "用途：确认指定 operationId 对应的入账状态及账本关联。使用：在提交或报告结果后查询，尤其适用于调用超时。")
    public Result<TransactionCreditVO> get(@PathVariable @NotBlank @Size(max = 128) String operationId) {
        return Result.success(toResponse(transactions.get(operationId)));
    }

    private static TransactionCreditVO toResponse(TransactionCredit value) {
        return new TransactionCreditVO(value.operationId(), value.state().name(), value.journalId(), value.accountReason());
    }
}
