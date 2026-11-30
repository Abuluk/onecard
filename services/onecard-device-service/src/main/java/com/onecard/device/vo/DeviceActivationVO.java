package com.onecard.device.vo;

import com.onecard.device.api.dto.DeviceStatus;

import java.time.Instant;
import java.util.UUID;

public record DeviceActivationVO(
        String tenantId,
        String terminalId,
        DeviceStatus status,
        UUID messageId,
        long localSeqNo,
        Instant verifiedAt) {
}
