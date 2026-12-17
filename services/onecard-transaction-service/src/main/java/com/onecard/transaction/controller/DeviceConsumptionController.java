package com.onecard.transaction.controller;

import com.onecard.common.result.Result;
import com.onecard.transaction.api.dto.TransactionDeviceConsumptionDTO;
import com.onecard.transaction.api.dto.TransactionDebitVO;
import com.onecard.transaction.entity.TransactionDebit;
import com.onecard.transaction.service.DeviceConsumptionEventHandler;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(
        name = "设备消费事件",
        description = "设备接入服务调用的消费事件处理接口。设备服务先持久化设备消息，再由交易服务按消息标识幂等处理。")
@Validated
@RequestMapping("/api/transactions/internal/v1/device-consumptions")
@ConditionalOnProperty(name = "onecard.transaction.api.enabled", havingValue = "true")
public class DeviceConsumptionController {

    private final DeviceConsumptionEventHandler consumptions;

    public DeviceConsumptionController(DeviceConsumptionEventHandler consumptions) {
        this.consumptions = consumptions;
    }

    @PostMapping
    @Operation(
            summary = "处理在线设备消费",
            description = "用途：将设备消费事件纳入交易风控和账户扣款流程。使用：由设备服务提交 TransactionDeviceConsumptionDTO，沿用设备原始消息标识。响应为交易当前状态，设备消息接收回执不等于账务终态。")
    public Result<TransactionDebitVO> submit(@Valid @RequestBody TransactionDeviceConsumptionDTO request) {
        return Result.success(toResponse(consumptions.submitOnline(request)));
    }

    private static TransactionDebitVO toResponse(TransactionDebit debit) {
        return new TransactionDebitVO(debit.operationId(), debit.state().name(), debit.journalId(),
                debit.riskReason(), debit.accountReason());
    }
}
