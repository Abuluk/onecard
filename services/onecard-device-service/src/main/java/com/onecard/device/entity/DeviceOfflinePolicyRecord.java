package com.onecard.device.entity;

import java.math.BigDecimal;
import java.util.UUID;

public record DeviceOfflinePolicyRecord(
        String tenantId,
        String terminalId,
        UUID accountId,
        UUID cardId,
        UUID reservationId,
        long policyVersion,
        BigDecimal maxTransactionAmount,
        String freezeEntriesJson) {
}
