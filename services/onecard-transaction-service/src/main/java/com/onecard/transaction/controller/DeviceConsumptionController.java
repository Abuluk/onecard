package com.onecard.transaction.controller;

import com.onecard.common.result.Result;
import com.onecard.transaction.api.dto.TransactionDeviceConsumptionDTO;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.service.DeviceConsumptionEventHandler;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/transactions/internal/v1/device-consumptions")
@ConditionalOnProperty(name = "onecard.transaction.api.enabled", havingValue = "true")
public class DeviceConsumptionController {

    private final DeviceConsumptionEventHandler consumptions;

    public DeviceConsumptionController(DeviceConsumptionEventHandler consumptions) {
        this.consumptions = consumptions;
    }

    @PostMapping
    public Result<TransactionDebitVO> submit(@Valid @RequestBody TransactionDeviceConsumptionDTO request) {
        return Result.success(toResponse(consumptions.submitOnline(request)));
    }

    private static TransactionDebitVO toResponse(TransactionDebit debit) {
        return new TransactionDebitVO(debit.operationId(), debit.state().name(), debit.journalId(),
                debit.riskReason(), debit.accountReason());
    }
}
