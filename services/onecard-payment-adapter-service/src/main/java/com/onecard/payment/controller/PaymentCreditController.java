package com.onecard.payment.controller;

import com.onecard.common.result.Result;
import com.onecard.payment.api.dto.PaymentCreditConfirmationDTO;
import com.onecard.payment.api.dto.PaymentCreditResultVO;
import com.onecard.payment.entity.PaymentCredit;
import com.onecard.payment.service.PaymentCreditService;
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
@RequestMapping("/api/payment-adapter/internal/v1/credits")
@ConditionalOnProperty(name = "onecard.payment.api.enabled", havingValue = "true")
public class PaymentCreditController {
    private final PaymentCreditService credits;

    public PaymentCreditController(PaymentCreditService credits) {
        this.credits = credits;
    }

    @PostMapping("/confirmed")
    public Result<PaymentCreditResultVO> confirm(@Valid @RequestBody PaymentCreditConfirmationDTO request) {
        return Result.success(toResponse(credits.submit(request)));
    }

    @GetMapping("/{operationId}")
    public Result<PaymentCreditResultVO> get(@PathVariable @NotBlank @Size(max = 128) String operationId) {
        return Result.success(toResponse(credits.get(operationId)));
    }

    private static PaymentCreditResultVO toResponse(PaymentCredit value) {
        return new PaymentCreditResultVO(value.operationId(), value.state().name(), value.accountJournalId(),
                value.transactionState());
    }
}
