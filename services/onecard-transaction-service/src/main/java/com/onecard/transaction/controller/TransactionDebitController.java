package com.onecard.transaction.controller;

import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.common.result.Result;
import com.onecard.transaction.api.dto.TransactionDebitDTO;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.service.TransactionDebitService;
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
@Validated
@RequestMapping("/api/transactions/internal/v1/debits")
@ConditionalOnProperty(name = "onecard.transaction.api.enabled", havingValue = "true")
public class TransactionDebitController {
    private final TransactionDebitService transactions;

    public TransactionDebitController(TransactionDebitService transactions) {
        this.transactions = transactions;
    }

    @PostMapping
    public Result<TransactionDebitVO> submit(@Valid @RequestBody TransactionDebitDTO request) {
        return Result.success(toResponse(transactions.submit(toAccountRequest(request))));
    }

    @GetMapping("/{operationId}")
    public Result<TransactionDebitVO> get(@PathVariable @NotBlank @Size(max = 128) String operationId) {
        return Result.success(toResponse(transactions.get(operationId)));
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
