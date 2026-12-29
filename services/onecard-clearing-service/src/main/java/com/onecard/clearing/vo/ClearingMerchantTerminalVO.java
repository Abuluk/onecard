package com.onecard.clearing.vo;

import java.time.Instant;

public record ClearingMerchantTerminalVO(String tenantId, String terminalId, String merchantId, String windowName,
        String status, Instant updatedAt) {
}
