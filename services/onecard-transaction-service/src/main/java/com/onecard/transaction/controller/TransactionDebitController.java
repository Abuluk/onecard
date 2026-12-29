package com.onecard.transaction.controller;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.common.result.Result;
import com.onecard.transaction.api.dto.TransactionDebitDTO;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.service.TransactionDebitService;
import com.onecard.transaction.service.TransactionDebitQueryService;
import com.onecard.transaction.service.VoucherRedemptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import com.onecard.common.exception.BizException;

@RestController
@Tag(
        name = "交易扣款",
        description = "交易服务内部扣款接口。交易服务负责编排风控判断、账户扣款和交易状态推进。调用方应使用稳定 operationId，并在超时后查询原操作。")
@Validated
@RequestMapping("/api/transactions/internal/v1/debits")
@ConditionalOnProperty(name = "onecard.transaction.api.enabled", havingValue = "true")
public class TransactionDebitController {
    private final TransactionDebitService transactions;
    private final TransactionDebitQueryService query;
    private final VoucherRedemptionService vouchers;

    @Autowired
    public TransactionDebitController(TransactionDebitService transactions, TransactionDebitQueryService query,
            VoucherRedemptionService vouchers) {
        this.transactions = transactions;
        this.query = query;
        this.vouchers = vouchers;
    }

    public TransactionDebitController(TransactionDebitService transactions, TransactionDebitQueryService query) {
        this(transactions, query, null);
    }

    @PostMapping
    @Operation(
            summary = "提交交易扣款",
            description = "用途：发起一笔需要风控和账户扣款的交易。使用：提交 TransactionDebitDTO，operationId 对同一业务请求保持不变。响应未到终态时调用查询接口确认，不能换新 ID 重复扣款。")
    public Result<TransactionDebitVO> submit(@Valid @RequestBody TransactionDebitDTO request) {
        return Result.success(toResponse(transactions.submit(toAccountRequest(request))));
    }

    @GetMapping("/{operationId}")
    @Operation(
            summary = "查询交易扣款状态",
            description = "用途：读取风险决定、账户处理状态和交易终态。使用：传入提交时的 operationId，适用于请求超时、调用失败或需要轮询状态的场景。")
    public Result<TransactionDebitVO> get(@PathVariable @NotBlank @Size(max = 128) String operationId) {
        try {
            return Result.success(query.get(operationId));
        } catch (BizException exception) {
            if ("NOT_FOUND".equals(exception.getCode())) {
                var redemption = vouchers == null ? null : vouchers.find(operationId);
                if (redemption != null && "REDEEMED".equals(redemption.status())
                        && new java.math.BigDecimal(redemption.accountAmount()).signum() == 0) {
                    return Result.success(new TransactionDebitVO(operationId, "COMPLETED", null, null, null));
                }
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            throw exception;
        }
    }

    private static DebitFundsDTO toAccountRequest(TransactionDebitDTO request) {
        return new DebitFundsDTO(request.operationId(), request.accountId(), request.cardId(), request.amount(),
                CurrencyCode.valueOf(request.currency().name()), request.sourceType(), request.sourceRef());
    }

    private static TransactionDebitVO toResponse(TransactionDebit value) {
        return new TransactionDebitVO(value.operationId(), value.state().name(), value.journalId(),
                value.riskReason(), value.accountReason());
    }
}
