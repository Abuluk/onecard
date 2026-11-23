package com.onecard.transaction.controller;

import com.onecard.common.result.Result;
import com.onecard.transaction.api.dto.TransactionCreditDTO;
import com.onecard.transaction.api.dto.TransactionCreditOutcomeDTO;
import com.onecard.transaction.api.dto.TransactionCreditVO;
import com.onecard.transaction.entity.TransactionCredit;
import com.onecard.transaction.service.TransactionCreditService;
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
@RequestMapping("/api/transactions/internal/v1/credits")
@ConditionalOnProperty(name = "onecard.transaction.api.enabled", havingValue = "true")
public class TransactionCreditController {
    private final TransactionCreditService transactions;

    public TransactionCreditController(TransactionCreditService transactions) {
        this.transactions = transactions;
    }

    @PostMapping
    public Result<TransactionCreditVO> submit(@Valid @RequestBody TransactionCreditDTO request) {
        return Result.success(toResponse(transactions.submit(request)));
    }

    @PostMapping("/{operationId}/outcome")
    public Result<TransactionCreditVO> outcome(@PathVariable @NotBlank @Size(max = 128) String operationId,
            @Valid @RequestBody TransactionCreditOutcomeDTO request) {
        return Result.success(toResponse(transactions.recordOutcome(operationId, request)));
    }

    @GetMapping("/{operationId}")
    public Result<TransactionCreditVO> get(@PathVariable @NotBlank @Size(max = 128) String operationId) {
        return Result.success(toResponse(transactions.get(operationId)));
    }

    private static TransactionCreditVO toResponse(TransactionCredit value) {
        return new TransactionCreditVO(value.operationId(), value.state().name(), value.journalId(), value.accountReason());
    }
}
