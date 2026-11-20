package com.onecard.transaction.controller;

import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.common.result.Result;
import com.onecard.transaction.service.TransactionDebitService;
import com.onecard.transaction.vo.TransactionDebitVO;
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
    public Result<TransactionDebitVO> submit(@Valid @RequestBody DebitFundsDTO request) {
        return Result.success(TransactionDebitVO.from(transactions.submit(request)));
    }

    @GetMapping("/{operationId}")
    public Result<TransactionDebitVO> get(@PathVariable @NotBlank @Size(max = 128) String operationId) {
        return Result.success(TransactionDebitVO.from(transactions.get(operationId)));
    }
}
