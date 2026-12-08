package com.onecard.device.vo;

import java.util.UUID;

public record DeviceDebitVO(
        String operationId,
        String state,
        UUID journalId,
        String riskReason,
        String accountReason) {
}
